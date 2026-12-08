package org.protege.ai.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolSchemas;
import org.protege.ai.api.AgentToolSource;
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

    public AgentToolJsonService(Iterable<? extends AgentToolSource<?, ?>> sources) {
        this(sources, OWLManager.getOWLDataFactory());
    }

    public AgentToolJsonService(Iterable<? extends AgentToolSource<?, ?>> sources, OWLDataFactory dataFactory) {
        this.dataFactory = Objects.requireNonNull(dataFactory);
        registry = new AgentToolRegistry(List.of(), this::prepare);
        sources.forEach(registry::register);
    }

    public AgentToolRegistry registry() {
        return registry;
    }

    private void prepare(AgentToolDefinition<?, ?> definition) {
        // Check and cache the contract before the registry constructs the tool.
        codecs.put(definition.name(), new ToolJsonCodec<>(definition, dataFactory));
    }

    @Override
    public Optional<AgentToolSchemas> findSchemas(String name) {
        return registry.findTool(name).map(definition -> codecs.get(definition.name()).schemas());
    }

    @Override
    public String exportDefinitions() {
        var catalog = catalogMapper.createArrayNode();
        try {
            for (var definition : registry.listTools()) {
                var entry = catalog.addObject()
                        .put("name", definition.name())
                        .put("description", definition.description());
                // Use the cached schema even if the registry closes after taking the tool list snapshot.
                entry.set("inputSchema", catalogMapper.readTree(codecs.get(definition.name()).schemas().inputSchema()));
            }
            return catalogMapper.writeValueAsString(catalog);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not export tool definitions", e);
        }
    }

    @Override
    public void dispose() {
        registry.dispose();
    }
}
