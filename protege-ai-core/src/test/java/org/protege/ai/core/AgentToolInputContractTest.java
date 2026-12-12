package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class AgentToolInputContractTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContractFactory inputs = new AgentToolInputContractFactory(jsonMapper);
    public record Text(String value) {}
    public record Nested(Text first, List<Text> items) {}
    public record Count(int value) {
        static int constructed;
        public Count { constructed++; }
    }
    public record Child(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "3") int count) {}
    public record Defaults(
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[{}]") List<Child> values,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"fallback\"") String note) {}
    public record InvalidDefault(
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"not-a-number\"") int value) {}
    public record RecursiveDefault(
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "{}") RecursiveDefault next) {}
    public record Generic<T>(T value) {}
    public record Checked(String value) {
        public Checked {
            if ("bad".equals(value)) throw new IllegalArgumentException("private constructor detail");
        }
    }

    @Test
    public void oneProcessorUsesEachCallsMatchingTypeAndSchema() throws Exception {
        var processor = new AgentToolInputProcessor(jsonCodec);
        var text = inputs.forType(Text.class);
        var number = inputs.forType(Count.class);
        assertSame(Text.class, text.getInputType());
        assertSame(Count.class, number.getInputType());
        var mapper = new ObjectMapper();
        assertEquals("string", text.getInputSchema().at("/properties/value/type").asText());
        assertEquals("integer", number.getInputSchema().at("/properties/value/type").asText());
        assertEquals(new Text("Pizza"), processor.process("{\"value\":\"Pizza\"}", text));
        assertEquals(7, processor.process("{\"value\":7}", number).value());
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"value\":7}", text));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"value\":\"Pizza\"}", number));
        assertEquals(new Text("Pasta"), processor.process("{\"value\":\"Pasta\"}", text));
    }

    @Test
    public void sharedContractDoesNotInsertDefaultsAcrossCallsAndProcessors() throws Exception {
        var contract = inputs.forType(Defaults.class);
        var codec = jsonCodec;
        var first = new AgentToolInputProcessor(codec);
        var second = new AgentToolInputProcessor(codec);
        var description = contract.getInputSchema();
        var value = first.process("{\"values\":[{\"count\":9}],\"note\":\"supplied\"}", contract);
        assertEquals(List.of(new Child(9)), value.values());
        assertEquals("supplied", value.note());
        value.values().clear();
        assertEquals(new Defaults(null, null), second.process("{}", contract));
        assertThrows(InvalidToolArgumentsException.class, () -> first.process("{\"note\":null}", contract));
        assertThrows(InvalidToolArgumentsException.class, () -> first.process("{\"values\":null}", contract));
        assertEquals(new Defaults(null, null), first.process("{}", contract));
        assertEquals(description, contract.getInputSchema());
    }

    @Test
    public void failuresAndDifferentInputTreesDoNotLeakIntoSubsequentCalls() throws Exception {
        var processor = new AgentToolInputProcessor(jsonCodec);
        var defaults = inputs.forType(Defaults.class);
        var text = inputs.forType(Text.class);
        var first = processor.process("{\"values\":[{\"count\":9}],\"note\":\"custom\"}", defaults);
        first.values().clear();
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"value\":null}", text));
        assertEquals(new Text("Pizza"), processor.process("{\"value\":\"Pizza\"}", text));
        assertEquals(new Defaults(null, null), processor.process("{}", defaults));
    }

    @Test
    public void invalidNumericValuesNeverReachTheRecordConstructor() throws Exception {
        var processor = new AgentToolInputProcessor(jsonCodec);
        var contract = inputs.forType(Count.class);
        Count.constructed = 0;
        for (String value : List.of("7.1", "2147483648", "null", "\"7\"")) {
            assertThrows(InvalidToolArgumentsException.class,
                    () -> processor.process("{\"value\":" + value + "}", contract));
        }
        assertEquals(0, Count.constructed);
        assertEquals(7, processor.process("{\"value\":7.0}", contract).value());
        assertEquals(1, Count.constructed);
    }

    @Test
    public void invalidAndRecursiveDefaultAnnotationsDoNotPreventPreparationOrChangeValidation() throws Exception {
        var invalid = inputs.forType(InvalidDefault.class);
        assertFalse(invalid.getInputSchema().at("/properties/value").has("default"));
        assertTrue(invalid.validate(jsonMapper.readTree("{\"value\":8}")).isEmpty());
        assertFalse(invalid.validate(jsonMapper.readTree("{\"value\":\"wrong\"}")).isEmpty());
        var contract = inputs.forType(RecursiveDefault.class);
        var input = jsonMapper.readTree("{}");
        assertTrue(contract.validate(input).isEmpty());
        assertEquals("{}", input.toString());
        assertEquals(new RecursiveDefault(null), new AgentToolInputProcessor(jsonCodec).process("{}", contract));
    }

    @Test
    public void absentPrimitiveDefaultsDoNotBypassTheExistingStrictBindingPolicy() throws Exception {
        var contract = inputs.forType(Child.class);
        var input = jsonMapper.readTree("{}");
        assertTrue(contract.validate(input).isEmpty());
        assertEquals("{}", input.toString());
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{}", contract));
        assertEquals(new Child(8), processor.process("{\"count\":8}", contract));
    }

    @Test
    public void accessorAndSpecificationMutationsCannotChangeSchemaOrValidation() throws Exception {
        var contract = inputs.forType(Nested.class);
        var expected = contract.getInputSchema();
        assertTrue(expected.has("$defs"));
        var first = contract.getInputSchema();
        var second = contract.getInputSchema();
        assertNotSame(first, second);
        assertNotSame(first.get("properties"), second.get("properties"));
        assertNotSame(first.get("$defs"), second.get("$defs"));
        ((ObjectNode) first.get("properties")).removeAll();
        ((ArrayNode) first.get("required")).removeAll();
        ((ObjectNode) first.get("$defs")).removeAll();
        var specification = jsonMapper.createObjectNode();
        specification.set("parameters", second);
        ((ObjectNode) specification.get("parameters")).removeAll();
        assertEquals(expected, contract.getInputSchema());
        String valid = "{\"first\":{\"value\":\"one\"},\"items\":[{\"value\":\"two\"}]}";
        assertTrue(contract.validate(jsonMapper.readTree(valid)).isEmpty());
        assertFalse(contract.validate(jsonMapper.readTree("{\"first\":{\"value\":7},\"items\":[]}")).isEmpty());
        assertFalse(contract.validate(jsonMapper.readTree("{\"first\":{\"value\":\"one\"},\"items\":[null]}")).isEmpty());
        assertEquals(new Nested(new Text("one"), List.of(new Text("two"))),
                new AgentToolInputProcessor(jsonCodec).process(valid, contract));
        assertEquals(expected, jsonMapper.readTree(contract.getInputSchema().toString()));
    }

    @Test
    public void contractPreparationRequiresAConcreteNonGenericRecord() {
        assertThrows(NullPointerException.class, () -> inputs.forType(null));
        assertThrows(IllegalArgumentException.class, () -> inputs.forType(Record.class));
        assertThrows(IllegalArgumentException.class, () -> inputs.forType(Generic.class));
    }

    @Test
    public void missingCollaboratorsAndInvalidInputsHaveTheirEstablishedErrors() {
        var contract = inputs.forType(Checked.class);
        assertThrows(NullPointerException.class, () -> new AgentToolInputProcessor(null));
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertThrows(NullPointerException.class, () -> processor.process("{}", null));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process(null, contract));
        var error = assertThrows(InvalidToolArgumentsException.class,
                () -> processor.process("{\"value\":\"bad\"}", contract));
        assertFalse(error.getMessage().contains("private constructor detail"));
        assertThrows(InvalidToolArgumentsException.class,
                () -> processor.process("{\"value\":\"a\",\"value\":\"b\"}", contract));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{} {}", contract));
    }

    @Test
    public void preparedContractDoesNotDependOnCallerSchemaResourceVisibility() throws Exception {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(new ClassLoader(null) {});
            var localMapper = ToolJsonConfiguration.createJsonMapper();
            var factory = new AgentToolInputContractFactory(localMapper);
            var localCodec = new ToolJsonCodec(localMapper.reader(), localMapper.writer());
            var contract = factory.forType(Defaults.class);
            var processor = new AgentToolInputProcessor(localCodec);
            assertEquals(new Defaults(null, null), processor.process("{}", contract));
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
