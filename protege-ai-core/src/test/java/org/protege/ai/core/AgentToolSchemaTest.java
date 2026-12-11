package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import org.junit.Test;
import org.semanticweb.owlapi.model.OWLClassExpression;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class AgentToolSchemaTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContractFactory inputs = new AgentToolInputContractFactory(jsonMapper);
    private final ObjectMapper mapper = new ObjectMapper();
    private final JsonSchemaFactory validator = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    public enum Scope { @JsonProperty("direct") DIRECT, ALL }
    public record Match(String label) {}
    @JsonClassDescription("Search arguments")
    public record Arguments(@JsonProperty("label") @JsonPropertyDescription("Label to find") String name,
                            Scope scope, List<Match> matches) {}
    public record Empty() {}

    private String schema(Class<?> input) {
        return new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper()).generateInputSchema(input);
    }

    private JsonSchema checkedSchema(String json) throws Exception {
        JsonNode schema = mapper.readTree(json);
        assertFalse(schema.has("$schema"));
        var meta = validator.getSchema(SchemaLocation.of("https://json-schema.org/draft/2020-12/schema"));
        assertTrue(meta.validate(schema).toString(), meta.validate(schema).isEmpty());
        return validator.getSchema(schema);
    }

    @Test
    public void schemasDescribeNamesEnumsAndNestedValuesWithoutToolsOrRegistry() throws Exception {
        var schema = schema(Arguments.class);
        var input = checkedSchema(schema);
        var tree = mapper.readTree(schema);
        assertEquals("Search arguments", tree.get("description").asText());
        assertEquals("Label to find", tree.at("/properties/label/description").asText());
        assertFalse(tree.get("properties").has("name"));
        for (String scope : List.of("direct", "ALL")) {
            String json = "{\"label\":\"Pizza\",\"scope\":\"" + scope + "\",\"matches\":[{\"label\":\"Pizza\"}]}";
            assertTrue(input.validate(mapper.readTree(json)).isEmpty());
        }
        assertEquals(schema, schema(Arguments.class));
    }

    @Test
    public void schemasRequireFieldsAndRejectNullsUnknownFieldsAndWrongValues() throws Exception {
        var input = checkedSchema(schema(Arguments.class));
        for (String json : List.of("null", "{}",
                "{\"label\":null,\"scope\":\"ALL\",\"matches\":[]}",
                "{\"label\":42,\"scope\":\"ALL\",\"matches\":[]}",
                "{\"label\":\"Pizza\",\"scope\":\"DIRECT\",\"matches\":[]}",
                "{\"label\":\"Pizza\",\"scope\":\"ALL\",\"matches\":[null]}",
                "{\"label\":\"Pizza\",\"scope\":\"ALL\",\"matches\":[{}]}",
                "{\"label\":\"Pizza\",\"scope\":\"ALL\",\"matches\":[],\"extra\":true}")) {
            assertFalse(json, input.validate(mapper.readTree(json)).isEmpty());
        }
    }

    public static class CountBean {
        private int count;
        public int getCount() { return count; }
        public void setCount(int count) { this.count = count; }
    }
    public static class ComputedResult {
        public int getCount() { return 7; }
    }
    public record Node(String label, List<Node> children) {}
    public record BeanArguments(CountBean value) {}

    @Test
    public void supportsBeansComputedResultsAndRecursiveRecords() throws Exception {
        var beans = inputs.forType(BeanArguments.class);
        var serializer = jsonCodec;
        var processor = new AgentToolInputProcessor(serializer);
        assertEquals(3, processor.process("{\"value\":{\"count\":3}}", beans).value().getCount());
        assertEquals("{\"count\":7}", serializer.serialize(new ComputedResult()));
        var recursive = inputs.forType(Node.class);
        String json = "{\"label\":\"root\",\"children\":[{\"label\":\"leaf\",\"children\":[]}]}";
        assertTrue(checkedSchema(schema(Node.class)).validate(mapper.readTree(json)).isEmpty());
        assertEquals(mapper.readTree(json), mapper.readTree(serializer.serialize(processor.process(json, recursive))));
    }

    @Test
    public void supportsEmptyRecordsAndBeanProperties() throws Exception {
        var contract = inputs.forType(Empty.class);
        var processor = new AgentToolInputProcessor(jsonCodec);
        var input = checkedSchema(schema(Empty.class));
        assertTrue(input.validate(mapper.readTree("{}")).isEmpty());
        assertFalse(input.validate(mapper.readTree("{\"extra\":true}")).isEmpty());
        assertEquals(new Empty(), processor.process("{}", contract));
        assertEquals("{\"count\":0}", jsonCodec.serialize(new CountBean()));
    }

    public record UnsupportedNested(List<OWLClassExpression> classes) {}
    public record RawCollection(List values) {}
    public record DynamicValue(Object value) {}
    public record UnappliedDefault(@JsonProperty(defaultValue = "ALL") Scope scope) {}
    public record CustomValue(String value) { @JsonValue public String json() { return value; } }
    public enum EmptyEnum {}
    public enum AmbiguousEnum { @JsonProperty("same") FIRST, @JsonProperty("same") SECOND }

    @Test
    public void defaultAnnotationOnAnImplicitlyRequiredFieldIsIgnored() throws Exception {
        var contract = new AgentToolInputContractFactory(ToolJsonConfiguration.createJsonMapper())
                .forType(UnappliedDefault.class);
        var mapper = new ObjectMapper();
        assertFalse(mapper.readTree(contract.getInputSchema()).at("/properties/scope").has("default"));
        assertFalse(contract.validate(mapper.readTree("{}")).isEmpty());
        assertTrue(contract.validate(mapper.readTree("{\"scope\":\"ALL\"}")).isEmpty());
    }

    @Test
    public void unsupportedInputsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> schema(UnsupportedNested.class));
        for (Class<?> type : List.of(RawCollection.class, DynamicValue.class,
                Map.class, List.class, byte[].class, char[].class, CustomValue.class,
                EmptyEnum.class, AmbiguousEnum.class, int.class, TextNode.class, Object.class)) {
            assertThrows(type.getName(), IllegalArgumentException.class,
                    () -> schema(type));
        }
    }
}
