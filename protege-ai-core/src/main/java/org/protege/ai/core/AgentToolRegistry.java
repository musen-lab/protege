package org.protege.ai.core;

import com.github.jsonldjava.shaded.com.google.common.collect.ImmutableList;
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

/**
 * An editor-window registry that loads agent tool plugins and owns their tool instances.
 *
 * <p>The registry validates and initializes tools before making them available by
 * name, then disposes them when it closes. Protégé creates it as an editor-kit
 * hook; standalone callers can instead supply plugins directly.
 */
public final class AgentToolRegistry extends OWLEditorKitHook implements ToolRegistry {

    /**
     * The editor-kit key under which the desktop hook publishes this registry.
     */
    public static final String ID = "org.protege.ai.core.AgentToolRegistry";

    private static final Logger logger = LoggerFactory.getLogger(AgentToolRegistry.class);

    private record Entry(String sourceId, AgentTool<?> tool) {}

    private final Map<String, Entry> tools = new LinkedHashMap<>();
    private final Map<String, String> claimedNames = new LinkedHashMap<>();

    private final boolean hookManaged;          // Whether Protégé manages this registry as an editor-kit hook.
    private boolean hookInitializationStarted;  // Whether desktop hook initialization has begun.
    private boolean disposed;                   // Whether the registry is closed.

    /**
     * Creates the desktop hook that Protégé initializes after supplying its editor kit.
     *
     * <p>Tool plugins are loaded by {@link #initialise()}, not by this constructor.
     */
    public AgentToolRegistry() {
        hookManaged = true;
    }

    /**
     * Creates a standalone registry and immediately registers the supplied plugins.
     *
     * <p>This registry does not use desktop hook initialization. Useful for testing
     * purposes. Call {@link #dispose()} when its tools are no longer needed.
     *
     * @param plugins the tool plugins to register, in iteration order
     */
    public AgentToolRegistry(Iterable<? extends AgentToolPlugin<?>> plugins) {
        hookManaged = false;
        plugins.forEach(this::register);
    }

    /**
     * Publishes this registry in its editor kit and loads that window's tool plugins.
     *
     * <p>Plugins are registered in plugin-ID order. Repeated calls do nothing once
     * initialization has started. If loading throws an uncaught runtime exception
     * or linkage error, the registry is disposed before the error is propagated.
     *
     * @throws IllegalStateException if the registry is closed, is standalone, or
     *         another registry is already published in the editor kit
     * @throws NullPointerException if no editor kit has been supplied
     */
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
            editorKit.put(ID, this);
            new AgentToolPluginLoader(editorKit).getPlugins().stream()
                    .sorted(Comparator.comparing(AgentToolPlugin::getId))
                    .forEach(this::register);
        } catch (RuntimeException | LinkageError e) {
            dispose();
            throw e;
        }
    }

    synchronized void requireAvailable() {
        if (disposed) {
            throw new IllegalStateException("Tool registry is closed");
        }
        if (hookManaged && !hookInitializationStarted) {
            throw new IllegalStateException("The agent tool registry hook has not initialized");
        }
    }

    /**
     * Creates, validates, and initializes a plugin's tool so callers can find it by name.
     *
     * <p>Tools with invalid metadata or previously claimed names are rejected before
     * initialization. A name remains claimed even if later validation or initialization
     * fails. Rejected tool instances are disposed, and plugin failures are logged.
     *
     * <p>This method is synchronized because registration must not race with other
     * registration, lookup, or disposal calls that access tool names and lifecycle state.
     * Plugin construction and initialization run under the same lock, so slow plugins
     * delay those operations.
     *
     * @param plugin the plugin that creates the tool
     * @return true if the tool was initialized and registered; false if it was rejected
     * @throws IllegalStateException if the registry is closed or its desktop hook
     *         has not initialized
     */
    public synchronized boolean register(AgentToolPlugin<?> plugin) {
        requireAvailable();
        AgentTool<?> tool = null;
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
            requireInputType(tool.getInputType());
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

    private static void requireInputType(Class<?> type) {
        Objects.requireNonNull(type, "Tool input type must not be null");
        if (!type.isRecord() || type.getTypeParameters().length != 0) {
            throw new IllegalArgumentException("Tool input type must be a concrete, non-generic record");
        }
    }

    /**
     * Lists the names of successfully registered tools in registration order.
     *
     * <p>This method is synchronized because creating the snapshot must not race
     * with registration or disposal that modifies the registered tools.
     *
     * @return an immutable snapshot of the tool names; empty after disposal
     */
    @Override
    public synchronized List<String> listTools() {
        return tools.values().stream()
                .map(Entry::tool)
                .map(AgentTool::getName)
                .collect(ImmutableList.toImmutableList());
    }

    /**
     * Finds a registered tool by name for inspection or invocation.
     *
     * <p>The registry retains ownership of the tool's lifecycle. A returned reference
     * does not prevent disposal; callers must coordinate execution with registry closure.
     *
     * <p>This method is synchronized because looking up a tool must not race with
     * registration or disposal that modifies the registered tools.
     *
     * @param name the registered tool name
     * @return the matching tool, or an empty optional if absent or the registry is closed
     */
    @Override
    public synchronized Optional<AgentTool<?>> findTool(String name) {
        return Optional.ofNullable(tools.get(name)).map(Entry::tool);
    }

    /**
     * Closes the registry and releases its tools in reverse registration order.
     *
     * <p>Tools are removed from lookup before cleanup begins, and further registration
     * is rejected. Cleanup failures are logged without preventing cleanup of the other
     * tools. Repeated calls do nothing; this method does not wait for running tool calls.
     */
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

    private static void disposeTool(AgentTool<?> tool, String sourceId) {
        try {
            tool.dispose();
        } catch (Exception | LinkageError e) {
            logger.warn("Could not dispose tool from '{}'", sourceId, e);
        }
    }
}
