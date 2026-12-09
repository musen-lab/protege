package org.protege.ai.core;

import org.protege.ai.api.AgentTool;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.protege.ai.api.ToolRegistry;
import org.protege.editor.core.Disposable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** Owns tool registration, discovery, and lifecycle for one editor kit. */
public final class AgentToolRegistry implements ToolRegistry, Disposable {
    private static final Logger logger = LoggerFactory.getLogger(AgentToolRegistry.class);

    private record Entry(String sourceId, AgentTool<?, ?> tool) {}

    private final Map<String, Entry> tools = new LinkedHashMap<>();
    private final Map<String, String> claimedNames = new LinkedHashMap<>();
    private final Consumer<AgentTool<?, ?>> checkContract;
    private boolean disposed;

    public AgentToolRegistry(Iterable<? extends AgentToolPlugin<?, ?>> plugins) {
        this(plugins, tool -> {});
    }

    // Desktop wiring checks JSON contracts without making the registry depend on a format.
    AgentToolRegistry(Iterable<? extends AgentToolPlugin<?, ?>> plugins,
                      Consumer<AgentTool<?, ?>> checkContract) {
        this.checkContract = Objects.requireNonNull(checkContract);
        plugins.forEach(this::register);
    }

    /** Constructs tools to read metadata; rejects invalid or duplicate tools before initialization. */
    public synchronized boolean register(AgentToolPlugin<?, ?> plugin) {
        if (disposed) {
            throw new IllegalStateException("Tool registry is closed");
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
