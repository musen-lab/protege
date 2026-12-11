package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.ToolNullable;

import java.util.List;

import static org.junit.Assert.*;

public class AgentToolInputContractTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContract.Factory inputs = new AgentToolInputContract.Factory(jsonMapper);
    public record Text(String value) {}
    public record Count(int value) {
        static int constructed;
        public Count { constructed++; }
    }
    public record Child(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "3") int count) {}
    public record Defaults(
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[{}]") List<Child> values,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"fallback\"") @ToolNullable String note) {}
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
        assertSame(Text.class, text.inputType());
        assertSame(Count.class, number.inputType());
        var mapper = new ObjectMapper();
        assertEquals("string", mapper.readTree(text.schemaJson()).at("/properties/value/type").asText());
        assertEquals("integer", mapper.readTree(number.schemaJson()).at("/properties/value/type").asText());
        assertEquals(new Text("Pizza"), processor.process("{\"value\":\"Pizza\"}", text));
        assertEquals(7, processor.process("{\"value\":7}", number).value());
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"value\":7}", text));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"value\":\"Pizza\"}", number));
        assertEquals(new Text("Pasta"), processor.process("{\"value\":\"Pasta\"}", text));
    }

    @Test
    public void sharedContractKeepsNestedDefaultsFreshAcrossCallsAndProcessors() throws Exception {
        var contract = inputs.forType(Defaults.class);
        var codec = jsonCodec;
        var first = new AgentToolInputProcessor(codec);
        var second = new AgentToolInputProcessor(codec);
        String description = contract.schemaJson();
        var value = first.process("{}", contract);
        assertEquals(List.of(new Child(3)), value.values());
        assertEquals("fallback", value.note());
        value.values().clear();
        assertEquals(new Defaults(List.of(new Child(3)), "fallback"), second.process("{}", contract));
        assertNull(first.process("{\"note\":null}", contract).note());
        assertThrows(InvalidToolArgumentsException.class, () -> first.process("{\"values\":null}", contract));
        assertEquals(new Defaults(List.of(new Child(3)), "fallback"), first.process("{}", contract));
        assertEquals(description, contract.schemaJson());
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
        assertEquals(new Defaults(List.of(new Child(3)), "fallback"), processor.process("{}", defaults));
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
    public void invalidOrRecursivelyExpandingDefaultsFailDuringPreparation() {
        assertThrows(IllegalArgumentException.class, () -> inputs.forType(InvalidDefault.class));
        assertThrows(IllegalArgumentException.class, () -> inputs.forType(RecursiveDefault.class));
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
            var factory = new AgentToolInputContract.Factory(localMapper);
            var localCodec = new ToolJsonCodec(localMapper.reader(), localMapper.writer());
            var contract = factory.forType(Defaults.class);
            var processor = new AgentToolInputProcessor(localCodec);
            assertEquals(new Defaults(List.of(new Child(3)), "fallback"), processor.process("{}", contract));
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
