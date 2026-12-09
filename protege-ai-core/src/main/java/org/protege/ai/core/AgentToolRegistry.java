package org.protege.ai.core;

import org.protege.ai.api.AgentTool;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.protege.ai.core.plugin.AgentToolPluginLoader;
import org.protege.ai.api.ToolRegistry;
import org.protege.editor.owl.model.OWLEditorKitHook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Loads tools eagerly as an editor-kit hook and owns their per-window lifecycle. */
public final class AgentToolRegistry extends OWLEditorKitHook implements ToolRegistry {
    public static final String ID = "org.protege.ai.core.AgentToolRegistry";

    private static final Logger logger = LoggerFactory.getLogger(AgentToolRegistry.class);

    private record Entry(String sourceId, AgentTool<?, ?> tool) {}

    private final Map<String, Entry> tools = new LinkedHashMap<>();
    private final Map<String, String> claimedNames = new LinkedHashMap<>();
    private final Consumer<AgentTool<?, ?>> checkContract;
    private final boolean hookManaged;
    private AgentToolJsonService jsonService;
    private boolean hookInitializationStarted;
    private boolean disposed;

    /** Used by Protégé; plugin loading starts in initialise(), after editor-kit setup. */
    public AgentToolRegistry() {
        hookManaged = true;
        checkContract = tool -> jsonService().prepare(tool);
    }

    /** Creates a standalone registry, without desktop hook setup or JSON validation. */
    public AgentToolRegistry(Iterable<? extends AgentToolPlugin<?, ?>> plugins) {
        this(plugins, tool -> {});
    }

    // Desktop wiring checks JSON contracts without making the registry depend on a format.
    AgentToolRegistry(Iterable<? extends AgentToolPlugin<?, ?>> plugins,
                      Consumer<AgentTool<?, ?>> checkContract) {
        this.checkContract = Objects.requireNonNull(checkContract);
        hookManaged = false;
        plugins.forEach(this::register);
    }

    @Override
    public synchronized void initialise() {
        if (disposed) {
            throw new IllegalStateException("Tool registry is closed");
        }
        if (!hookManaged) {
            throw new IllegalStateException("Standalone registries do not use desktop hook initialization");
        }
        if (hookInitializationStarted) {
            return;
        }
        var editorKit = Objects.requireNonNull(getEditorKit(), "Editor kit must be supplied before initialization");
        var existing = editorKit.get(ID);
        if (existing != null && existing != this) {
            throw new IllegalStateException("The editor kit already has an agent tool registry");
        }
        hookInitializationStarted = true;
        try {
            jsonService = new AgentToolJsonService(this, editorKit.getOWLModelManager().getOWLDataFactory());
            // Publish before tool callbacks. Initializers later stores this same object under this same ID.
            editorKit.put(ID, this);
            new AgentToolPluginLoader(editorKit).getPlugins().stream()
                    .sorted(Comparator.comparing(AgentToolPlugin::getId))
                    .forEach(this::register);
        } catch (RuntimeException | LinkageError e) {
            dispose();
            throw e;
        }
    }

    synchronized AgentToolJsonService jsonService() {
        if (disposed) {
            throw new IllegalStateException("Tool registry is closed");
        }
        if (jsonService == null) {
            throw new IllegalStateException("The agent tool registry hook has not initialized its JSON service");
        }
        return jsonService;
    }

    /** Constructs tools to read metadata; rejects invalid or duplicate tools before initialization. */
    public synchronized boolean register(AgentToolPlugin<?, ?> plugin) {
        if (disposed) {
            throw new IllegalStateException("Tool registry is closed");
        }
        if (hookManaged && jsonService == null) {
            throw new IllegalStateException("The agent tool registry hook must initialize before registration");
        }
        AgentTool<?, ?> tool = null;
        String sourceId = "<unknown>";
        try {
            sourceId = Objects.requireNonNull(plugin.getId());
            tool = Objects.requireNonNull(plugin.newInstance(), "Tool plugin returned null");
            String name = requireText(tool.getName(), "Tool name");
            String previous = claimedNames.putIfAbsent(name, sourceId);
            if (previous != null) {
                logger.warn("Rejecting tool '{}' from '{}': already claimed by '{}'", name, sourceId, previous);
                disposeTool(tool, sourceId);
                return false;
            }
            requireText(tool.getDescription(), "Tool description");
            requireRootType(tool.getInputType(), "input");
            requireRootType(tool.getOutputType(), "output");
            checkContract.accept(tool);
            tool.initialise();
            tools.put(name, new Entry(sourceId, tool));
            return true;
        } catch (Exception | LinkageError e) {
            logger.warn("Could not load tool from '{}'", sourceId, e);
            if (tool != null) {
                disposeTool(tool, sourceId);
            }
            return false;
        }
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value;
    }

    private static void requireRootType(Class<?> type, String label) {
        Objects.requireNonNull(type, "Tool " + label + " type must not be null");
        if (type.isPrimitive() || type.getTypeParameters().length != 0) {
            throw new IllegalArgumentException("Tool " + label
                    + " type must be a non-generic reference class; use a concrete wrapper for generic roots");
        }
    }

    @Override
    public synchronized List<? extends AgentTool<?, ?>> listTools() {
        return tools.values().stream().map(Entry::tool).toList();
    }

    @Override
    public synchronized Optional<AgentTool<?, ?>> findTool(String name) {
        return Optional.ofNullable(tools.get(name)).map(Entry::tool);
    }

    /** Disposes the registered tools exactly once, in reverse registration order. */
    @Override
    public void dispose() {
        List<Entry> owned;
        synchronized (this) {
            if (disposed) {
                return;
            }
            disposed = true;
            owned = new ArrayList<>(tools.values());
            tools.clear();
            claimedNames.clear();
        }
        for (Entry entry : owned.reversed()) {
            disposeTool(entry.tool(), entry.sourceId());
        }
    }

    private static void disposeTool(AgentTool<?, ?> tool, String sourceId) {
        try {
            tool.dispose();
        } catch (Exception | LinkageError e) {
            logger.warn("Could not dispose tool from '{}'", sourceId, e);
        }
    }
}
