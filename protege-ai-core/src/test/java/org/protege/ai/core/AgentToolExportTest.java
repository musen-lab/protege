package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolSource;
import org.protege.ai.api.JsonToolService;
import org.protege.ai.api.ToolNullable;
import org.semanticweb.owlapi.model.OWLClass;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class AgentToolExportTest {
    private final ObjectMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private final JsonSchemaFactory validator = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    public enum Scope { DIRECT, ALL }

    public record Arguments(String label, int limit,
                            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope,
                            @JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String note) {}

    public record Node(String label, List<Node> children) {}

    public record DecimalArgument(
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "0.12345678901234567890123456789")
            BigDecimal amount) {}

    private <I> AgentToolSource<I, String> source(String id, String name, String description, Class<I> input) {
        var definition = new AgentToolDefinition<>(name, description, input, String.class);
        return new AgentToolSource<>() {
            public String getId() { return id; }
            public AgentToolDefinition<I, String> getDefinition() { return definition; }
            public AgentTool<I, String> newInstance() {
                return new ToolStub<>(definition, arguments -> {
                    fail("Export must not invoke tools");
                    return "unused";
                });
            }
        };
    }

    private JsonSchema checkedSchema(JsonNode schema) {
        assertTrue("inputSchema must be an object, not a JSON string", schema.isObject());
        var meta = validator.getSchema(SchemaLocation.of(schema.get("$schema").asText()));
        assertTrue(meta.validate(schema).toString(), meta.validate(schema).isEmpty());
        return validator.getSchema(schema);
    }

    @Test
    public void exportsEachRegisteredToolOnceAndExcludesRejectedSources() throws Exception {
        String description = "Find \"Pizza\"\nwith a backslash \\ and café";
        var jsonTools = new AgentToolJsonService(List.of(
                source("plugin.search", "search", description, Arguments.class),
                source("other.echo", "echo", "Return text", String.class)));
        try {
            assertFalse(jsonTools.registry().register(source("duplicate.search", "search", "Wrong description", String.class)));
            var disposed = new AtomicInteger();
            assertFalse(jsonTools.registry().register(new AgentToolSource<String, String>() {
                public String getId() { return "plugin.failed"; }
                public AgentToolDefinition<String, String> getDefinition() {
                    return new AgentToolDefinition<>("failed", "Fails during initialization", String.class, String.class);
                }
                public AgentTool<String, String> newInstance() {
                    return new AgentTool<>() {
                        public AgentToolDefinition<String, String> getDefinition() {
                            return new AgentToolDefinition<>("failed", "Fails during initialization", String.class, String.class);
                        }
                        public void initialise() { throw new IllegalStateException("Cannot initialize"); }
                        public String execute(String arguments) { throw new AssertionError("Rejected tool invoked"); }
                        public void dispose() { disposed.incrementAndGet(); }
                    };
                }
            }));
            assertEquals(1, disposed.get());

            JsonToolService api = jsonTools;
            String exported = api.exportDefinitions();
            var catalog = mapper.readTree(exported);
            assertTrue(catalog.isArray());
            assertEquals(2, catalog.size());
            assertEquals("search", catalog.get(0).get("name").asText());
            assertEquals(description, catalog.get(0).get("description").asText());
            assertEquals("echo", catalog.get(1).get("name").asText());
            assertEquals("Return text", catalog.get(1).get("description").asText());
            for (var entry : catalog) {
                assertEquals(3, entry.size());
                var schema = entry.get("inputSchema");
                checkedSchema(schema);
                assertEquals(mapper.readTree(api.findSchemas(entry.get("name").asText()).orElseThrow().inputSchema()), schema);
            }
            assertEquals(exported, api.exportDefinitions());
        } finally {
            jsonTools.dispose();
        }
    }

    @Test
    public void exportedSchemaPreservesRequiredOptionalAndNullableFields() throws Exception {
        var jsonTools = new AgentToolJsonService(List.of(source("plugin.search", "search", "Find entities", Arguments.class)));
        try {
            var schema = mapper.readTree(jsonTools.exportDefinitions()).get(0).get("inputSchema");
            var input = checkedSchema(schema);
            assertEquals("object", schema.get("type").asText());
            assertEquals("string", schema.at("/properties/label/type").asText());
            assertEquals("integer", schema.at("/properties/limit/type").asText());
            assertEquals(2, schema.get("required").size());
            assertTrue(schema.get("required").toString().contains("\"label\""));
            assertTrue(schema.get("required").toString().contains("\"limit\""));
            assertEquals("ALL", schema.at("/properties/scope/default").asText());
            for (String json : List.of("{\"label\":\"Pizza\",\"limit\":5}",
                    "{\"label\":\"Pizza\",\"limit\":5,\"scope\":\"DIRECT\",\"note\":null}")) {
                assertTrue(json, input.validate(mapper.readTree(json)).isEmpty());
            }
            for (String json : List.of("{\"limit\":5}", "{\"label\":\"Pizza\"}",
                    "{\"label\":42,\"limit\":5}", "{\"label\":\"Pizza\",\"limit\":\"5\"}",
                    "{\"label\":\"Pizza\",\"limit\":5,\"scope\":null}",
                    "{\"label\":\"Pizza\",\"limit\":5,\"scope\":\"UNKNOWN\"}")) {
                assertFalse(json, input.validate(mapper.readTree(json)).isEmpty());
            }
        } finally {
            jsonTools.dispose();
        }
    }

    @Test
    public void exportedSchemasKeepOwlClassAndRecursiveContractsIntact() throws Exception {
        var jsonTools = new AgentToolJsonService(List.of(
                source("plugin.class", "class_reference", "Read a class", OWLClass.class),
                source("plugin.tree", "tree", "Read a tree", Node.class)));
        try {
            var catalog = mapper.readTree(jsonTools.exportDefinitions());
            var owl = catalog.get(0).get("inputSchema");
            assertEquals("string", owl.get("type").asText());
            assertEquals("iri", owl.get("format").asText());
            assertTrue(checkedSchema(owl).validate(mapper.readTree("\"https://example.org/Pizza\"")).isEmpty());
            var tree = catalog.get(1).get("inputSchema");
            assertEquals(mapper.readTree(jsonTools.findSchemas("tree").orElseThrow().inputSchema()), tree);
            assertTrue(checkedSchema(tree).validate(mapper.readTree(
                    "{\"label\":\"root\",\"children\":[{\"label\":\"leaf\",\"children\":[]}]}")).isEmpty());
        } finally {
            jsonTools.dispose();
        }
    }

    @Test
    public void exportingDoesNotRoundDecimalDefaults() throws Exception {
        var jsonTools = new AgentToolJsonService(List.of(source("plugin.decimal", "decimal", "Use a decimal", DecimalArgument.class)));
        try {
            var schema = mapper.readTree(jsonTools.exportDefinitions()).get(0).get("inputSchema");
            assertEquals(0, new BigDecimal("0.12345678901234567890123456789")
                    .compareTo(schema.at("/properties/amount/default").decimalValue()));
            checkedSchema(schema);
        } finally {
            jsonTools.dispose();
        }
    }

    @Test
    public void exportReflectsRegistrationAndClosureWithoutChangingEarlierSnapshots() throws Exception {
        var jsonTools = new AgentToolJsonService(List.of());
        try {
            assertEquals("[]", jsonTools.exportDefinitions());
            assertTrue(jsonTools.registry().register(source("plugin.echo", "echo", "Return text", String.class)));
            String beforeClosure = jsonTools.exportDefinitions();
            assertEquals(1, mapper.readTree(beforeClosure).size());
            jsonTools.dispose();
            assertEquals("[]", jsonTools.exportDefinitions());
            assertEquals("echo", mapper.readTree(beforeClosure).get(0).get("name").asText());
        } finally {
            jsonTools.dispose();
        }
    }
}
