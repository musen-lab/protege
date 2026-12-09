package org.protege.ai.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolSchemas;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.protege.ai.api.JsonToolService;
import org.protege.editor.core.Disposable;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLDataFactory;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Owns JSON contracts for one registry. */
public final class AgentToolJsonService implements JsonToolService, Disposable {
    private final ObjectMapper catalogMapper = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();
    private final Map<String, ToolJsonCodec<?, ?>> codecs = new ConcurrentHashMap<>();
    private final OWLDataFactory dataFactory;
    private final AgentToolRegistry registry;
    private final boolean ownsRegistry;

    public AgentToolJsonService(Iterable<? extends AgentToolPlugin<?, ?>> plugins) {
        this(plugins, OWLManager.getOWLDataFactory());
    }

    public AgentToolJsonService(Iterable<? extends AgentToolPlugin<?, ?>> plugins, OWLDataFactory dataFactory) {
        this.dataFactory = Objects.requireNonNull(dataFactory);
        registry = new AgentToolRegistry(List.of(), this::prepare);
        ownsRegistry = true;
        plugins.forEach(registry::register);
    }

    /** Desktop companion: the registry hook owns tools and this service borrows that registry. */
    AgentToolJsonService(AgentToolRegistry registry, OWLDataFactory dataFactory) {
        this.registry = Objects.requireNonNull(registry);
        this.dataFactory = Objects.requireNonNull(dataFactory);
        ownsRegistry = false;
    }

    public AgentToolRegistry registry() {
        return registry;
    }

    void prepare(AgentTool<?, ?> tool) {
        // Read explicit type accessors and check the contract before initialization.
        codecs.put(tool.getName(), new ToolJsonCodec<>(tool, dataFactory));
    }

    @Override
    public Optional<AgentToolSchemas> findSchemas(String name) {
        return registry.findTool(name).map(tool -> codecs.get(tool.getName()).schemas());
    }

    @Override
    public String exportDefinitions() {
        var catalog = catalogMapper.createArrayNode();
        try {
            for (var tool : registry.listTools()) {
                var entry = catalog.addObject()
                        .put("name", tool.getName())
                        .put("description", tool.getDescription());
                // Use the cached schema even if the registry closes after taking the tool list snapshot.
                entry.set("inputSchema", catalogMapper.readTree(codecs.get(tool.getName()).schemas().inputSchema()));
            }
            return catalogMapper.writeValueAsString(catalog);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not export tool definitions", e);
        }
    }

    /** Closes standalone owned registries; desktop registry lifetime belongs to the hook. */
    @Override
    public void dispose() {
        if (ownsRegistry) {
            registry.dispose();
        }
    }
}
