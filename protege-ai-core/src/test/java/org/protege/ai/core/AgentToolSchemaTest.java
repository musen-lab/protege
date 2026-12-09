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
    private final ObjectMapper mapper = new ObjectMapper();
    private final JsonSchemaFactory validator = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    public enum Scope { @JsonProperty("direct") DIRECT, ALL }
    public record Match(String label) {}
    @JsonClassDescription("Search arguments")
    public record Arguments(@JsonProperty("label") @JsonPropertyDescription("Label to find") String name,
                            Scope scope, List<Match> matches) {}
    public record Result(List<Match> matches, Scope scope) {}
    public record Empty() {}

    private JsonSchema checkedSchema(String json) throws Exception {
        JsonNode schema = mapper.readTree(json);
        var meta = validator.getSchema(SchemaLocation.of(schema.get("$schema").asText()));
        assertTrue(meta.validate(schema).toString(), meta.validate(schema).isEmpty());
        return validator.getSchema(schema);
    }

    @Test
    public void schemasDescribeNamesEnumsAndNestedValuesWithoutToolsOrRegistry() throws Exception {
        var codec = new ToolJsonCodec<>(Arguments.class, Result.class);
        var schemas = codec.schemas();
        var input = checkedSchema(schemas.inputSchema());
        var output = checkedSchema(schemas.outputSchema());
        var tree = mapper.readTree(schemas.inputSchema());
        assertEquals("Search arguments", tree.get("description").asText());
        assertEquals("Label to find", tree.at("/properties/label/description").asText());
        assertFalse(tree.get("properties").has("name"));
        for (String scope : List.of("direct", "ALL")) {
            String json = "{\"label\":\"Pizza\",\"scope\":\"" + scope + "\",\"matches\":[{\"label\":\"Pizza\"}]}";
            assertTrue(input.validate(mapper.readTree(json)).isEmpty());
            assertTrue(output.validate(mapper.readTree("{\"matches\":[{\"label\":\"Pizza\"}],\"scope\":\"" + scope + "\"}")).isEmpty());
        }
        assertSame(schemas, codec.schemas());
    }

    @Test
    public void schemasRequireFieldsAndRejectNullsUnknownFieldsAndWrongValues() throws Exception {
        var schemas = new ToolJsonCodec<>(Arguments.class, Result.class).schemas();
        var input = checkedSchema(schemas.inputSchema());
        for (String json : List.of("null", "{}",
                "{\"label\":null,\"scope\":\"ALL\",\"matches\":[]}",
                "{\"label\":42,\"scope\":\"ALL\",\"matches\":[]}",
                "{\"label\":\"Pizza\",\"scope\":\"DIRECT\",\"matches\":[]}",
                "{\"label\":\"Pizza\",\"scope\":\"ALL\",\"matches\":[null]}",
                "{\"label\":\"Pizza\",\"scope\":\"ALL\",\"matches\":[{}]}",
                "{\"label\":\"Pizza\",\"scope\":\"ALL\",\"matches\":[],\"extra\":true}")) {
            assertFalse(json, input.validate(mapper.readTree(json)).isEmpty());
        }
        var output = checkedSchema(schemas.outputSchema());
        assertTrue(output.validate(mapper.readTree("{\"matches\":[],\"scope\":\"ALL\"}")).isEmpty());
        assertFalse(output.validate(mapper.readTree("{\"matches\":[null],\"scope\":\"ALL\"}")).isEmpty());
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

    @Test
    public void supportsBeansComputedResultsAndRecursiveRecords() throws Exception {
        var beans = new ToolJsonCodec<>(CountBean.class, ComputedResult.class);
        assertEquals(3, beans.readArguments("{\"count\":3}").getCount());
        assertEquals("{\"count\":7}", beans.writeResult(new ComputedResult()));
        assertEquals("integer", mapper.readTree(beans.schemas().outputSchema()).at("/properties/count/type").asText());
        var recursive = new ToolJsonCodec<>(Node.class, Node.class);
        String json = "{\"label\":\"root\",\"children\":[{\"label\":\"leaf\",\"children\":[]}]}";
        assertTrue(checkedSchema(recursive.schemas().inputSchema()).validate(mapper.readTree(json)).isEmpty());
        assertEquals(mapper.readTree(json), mapper.readTree(recursive.writeResult(recursive.readArguments(json))));
    }

    @Test
    public void supportsEmptyRecordsAndBeanProperties() throws Exception {
        var codec = new ToolJsonCodec<>(Empty.class, CountBean.class);
        var input = checkedSchema(codec.schemas().inputSchema());
        assertTrue(input.validate(mapper.readTree("{}")).isEmpty());
        assertFalse(input.validate(mapper.readTree("{\"extra\":true}")).isEmpty());
        assertEquals(new Empty(), codec.readArguments("{}"));
        assertEquals("{\"count\":0}", codec.writeResult(new CountBean()));
    }

    public record UnsupportedNested(List<OWLClassExpression> classes) {}
    public record RawCollection(List values) {}
    public record DynamicValue(Object value) {}
    public record UnappliedDefault(@JsonProperty(defaultValue = "ALL") Scope scope) {}
    public record CustomValue(String value) { @JsonValue public String json() { return value; } }
    public enum EmptyEnum {}
    public enum AmbiguousEnum { @JsonProperty("same") FIRST, @JsonProperty("same") SECOND }

    @Test
    public void unsupportedTypesFailOnlyWhenAJsonCodecIsRequested() {
        for (Class<?> type : List.of(UnsupportedNested.class, RawCollection.class, DynamicValue.class,
                Map.class, List.class, byte[].class, char[].class, UnappliedDefault.class, CustomValue.class,
                EmptyEnum.class, AmbiguousEnum.class, int.class, TextNode.class, Object.class)) {
            assertThrows(type.getName(), IllegalArgumentException.class, () -> new ToolJsonCodec<>(type, String.class));
            assertThrows(type.getName(), IllegalArgumentException.class, () -> new ToolJsonCodec<>(String.class, type));
        }
    }
}
