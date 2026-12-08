package org.protege.ai.core;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolSource;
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

    private static final class Entry<I, O> {
        final String sourceId;
        final AgentToolDefinition<I, O> definition;
        final AgentTool<I, O> tool;

        Entry(String sourceId, AgentToolDefinition<I, O> definition, AgentTool<I, O> tool) {
            this.sourceId = sourceId;
            this.definition = definition;
            this.tool = tool;
        }
    }

    private final Map<String, Entry<?, ?>> tools = new LinkedHashMap<>();
    private final Map<String, String> claimedNames = new LinkedHashMap<>();
    private final Consumer<AgentToolDefinition<?, ?>> checkDefinition;
    private boolean disposed;

    public AgentToolRegistry(Iterable<? extends AgentToolSource<?, ?>> sources) {
        this(sources, definition -> {});
    }

    // The desktop wiring supplies its contract check without making the registry depend on a format.
    AgentToolRegistry(Iterable<? extends AgentToolSource<?, ?>> sources,
                      Consumer<AgentToolDefinition<?, ?>> checkDefinition) {
        this.checkDefinition = Objects.requireNonNull(checkDefinition);
        sources.forEach(this::register);
    }

    /** Rejects duplicate names before constructing the second tool. */
    public synchronized <I, O> boolean register(AgentToolSource<I, O> source) {
        if (disposed) {
            throw new IllegalStateException("Tool registry is closed");
        }
        AgentTool<I, O> tool = null;
        String sourceId = "<unknown>";
        try {
            sourceId = Objects.requireNonNull(source.getId());
            AgentToolDefinition<I, O> definition = Objects.requireNonNull(source.getDefinition());
            String previous = claimedNames.putIfAbsent(definition.name(), sourceId);
            if (previous != null) {
                logger.warn("Rejecting tool '{}' from '{}': already claimed by '{}'",
                        definition.name(), sourceId, previous);
                return false;
            }
            checkDefinition.accept(definition);
            tool = Objects.requireNonNull(source.newInstance(), "Tool factory returned null");
            if (!definition.equals(tool.getDefinition())) {
                throw new IllegalArgumentException("Tool definition does not match its factory's definition");
            }
            tool.initialise();
            tools.put(definition.name(), new Entry<>(sourceId, definition, tool));
            return true;
        } catch (Exception | LinkageError e) {
            logger.warn("Could not load tool from '{}'", sourceId, e);
            if (tool != null) {
                disposeTool(tool, sourceId);
            }
            return false;
        }
    }

    @Override
    public synchronized List<AgentToolDefinition<?, ?>> listTools() {
        return tools.values().stream().<AgentToolDefinition<?, ?>>map(entry -> entry.definition).toList();
    }

    @Override
    public synchronized Optional<AgentToolDefinition<?, ?>> findTool(String name) {
        return Optional.ofNullable(tools.get(name)).map(entry -> entry.definition);
    }

    /** Disposes the registered tools exactly once, in reverse registration order. */
    @Override
    public void dispose() {
        List<Entry<?, ?>> idle = new ArrayList<>();
        synchronized (this) {
            if (disposed) {
                return;
            }
            disposed = true;
            idle.addAll(tools.values());
            tools.clear();
            claimedNames.clear();
        }
        for (Entry<?, ?> entry : idle.reversed()) {
            disposeTool(entry.tool, entry.sourceId);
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
