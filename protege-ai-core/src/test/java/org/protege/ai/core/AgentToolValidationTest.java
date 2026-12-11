package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class AgentToolValidationTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContractFactory inputs = new AgentToolInputContractFactory(jsonMapper);
    public enum Scope { DIRECT, ALL }
    public record Search(String label,
                         @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope,
                         @JsonProperty(isRequired = OptBoolean.FALSE) String note) {}
    public record RequiredDefault(@JsonProperty(isRequired = OptBoolean.TRUE, defaultValue = "\"ALL\"") Scope scope) {}
    public record OptionalWithoutValue(@JsonProperty(isRequired = OptBoolean.FALSE) String text) {}
    public record OptionalPrimitive(@JsonProperty(isRequired = OptBoolean.FALSE) int count) {}
    public record BadJson(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "ALL") Scope scope) {}
    public record BadEnum(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"WRONG\"") Scope scope) {}
    public record BadNull(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "null") String text) {}
    public record BadNumber(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "2147483648") int count) {}
    public record RecursiveDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "{}") RecursiveDefault next) {}

    @Test
    public void rejectsInvalidDeclarationsWhenPreparingAnInputContract() {
        assertThrows(NullPointerException.class, () -> inputs.forType(null));
        assertThrows(IllegalArgumentException.class, () -> inputs.forType(Record.class));
        assertThrows(IllegalArgumentException.class, () -> new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper()).generateInputSchema(String.class));
    }

    @Test
    public void schemasKeepOptionalAndNullRulesWithoutAdvertisingDefaultPolicy() throws Exception {
        var schema = new ObjectMapper().readTree(new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper()).generateInputSchema(Search.class));
        assertEquals("[\"label\"]", schema.get("required").toString());
        assertFalse(schema.at("/properties/scope").has("default"));
        assertEquals("string", schema.at("/properties/note/type").asText());
    }

    @Test
    public void defaultAnnotationsAreNotCheckedButRequiredAndTypeConstraintsStillApply() throws Exception {
        for (Class<? extends Record> type : List.<Class<? extends Record>>of(
                BadJson.class, BadEnum.class, BadNull.class, BadNumber.class, RecursiveDefault.class)) {
            var contract = inputs.forType(type);
            var input = jsonMapper.readTree("{}");
            assertTrue(type.getName(), contract.validate(input).isEmpty());
            assertEquals("{}", input.toString());
        }
        var required = inputs.forType(RequiredDefault.class);
        assertFalse(required.validate(jsonMapper.readTree("{}")).isEmpty());
        assertTrue(required.validate(jsonMapper.readTree("{\"scope\":\"ALL\"}")).isEmpty());
        assertFalse(required.validate(jsonMapper.readTree("{\"scope\":\"WRONG\"}")).isEmpty());
        assertFalse(inputs.forType(BadNull.class).validate(jsonMapper.readTree("{\"text\":null}")).isEmpty());
        assertFalse(inputs.forType(BadNumber.class).validate(jsonMapper.readTree("{\"count\":2147483648}")).isEmpty());
    }

    @Test
    public void optionalNonnullableFieldsNeedNoDefaultButStillRejectExplicitNull() throws Exception {
        var contract = inputs.forType(OptionalWithoutValue.class);
        var input = jsonMapper.readTree("{}");
        assertTrue(contract.validate(input).isEmpty());
        assertEquals("{}", input.toString());
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertEquals(new OptionalWithoutValue(null), processor.process("{}", contract));
        assertEquals(new OptionalWithoutValue("supplied"), processor.process("{\"text\":\"supplied\"}", contract));
        var errors = contract.validate(jsonMapper.readTree("{\"text\":null}"));
        assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.contains("/text")));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"text\":null}", contract));
        var primitive = inputs.forType(OptionalPrimitive.class);
        assertTrue(primitive.validate(jsonMapper.readTree("{}")).isEmpty());
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{}", primitive));
        assertEquals(new OptionalPrimitive(8), processor.process("{\"count\":8}", primitive));
    }

    @Test
    public void loadsSchemaResourcesEvenWhenTheCallerCannotSeeThem() throws Exception {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(new ClassLoader(null) {});
            var localMapper = ToolJsonConfiguration.createJsonMapper();
            var factory = new AgentToolInputContractFactory(localMapper);
            var localCodec = new ToolJsonCodec(localMapper.reader(), localMapper.writer());
            var contract = factory.forType(Search.class);
            var processor = new AgentToolInputProcessor(localCodec);
            assertEquals(new Search("Pizza", null, null), processor.process("{\"label\":\"Pizza\"}", contract));
        } finally { thread.setContextClassLoader(previous); }
    }

    @Test
    public void leavesDefaultsUnappliedAndRejectsMalformedOrMismatchedInput() throws Exception {
        var contract = inputs.forType(Search.class);
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertEquals(new Search("Pizza", null, null), processor.process("{\"label\":\"Pizza\"}", contract));
        assertEquals(new Search("Pizza", Scope.DIRECT, "supplied"),
                processor.process("{\"label\":\"Pizza\",\"scope\":\"DIRECT\",\"note\":\"supplied\"}", contract));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process(null, contract));
        for (String input : List.of("", "not json", "null", "{}", "{\"label\":null}",
                "{\"label\":42}", "{\"label\":\"Pizza\",\"scope\":null}", "{\"label\":\"Pizza\",\"note\":null}",
                "{\"label\":\"Pizza\",\"scope\":\"WRONG\"}", "{\"label\":\"Pizza\",\"extra\":true}",
                "{\"label\":\"Pizza\",\"label\":\"Other\"}", "{\"label\":\"Pizza\"} {}")) {
            assertThrows(input, InvalidToolArgumentsException.class, () -> processor.process(input, contract));
        }
        var error = assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"label\":null}", contract));
        assertTrue(error.getMessage().contains("/label"));
    }

    public record Child(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "3") int count) {}
    public record Parent(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[{}]") List<Child> children) {}

    @Test
    public void suppliedCollectionsStayIndependentAndDefaultsStayUnapplied() throws Exception {
        var contract = inputs.forType(Parent.class);
        var processor = new AgentToolInputProcessor(jsonCodec);
        processor.process("{\"children\":[{\"count\":9}]}", contract).children().clear();
        assertNull(processor.process("{}", contract).children());
        assertEquals(List.of(new Child(5)), processor.process("{\"children\":[{\"count\":5}]}", contract).children());
        var recursive = inputs.forType(RecursiveDefault.class);
        assertEquals(new RecursiveDefault(null), processor.process("{}", recursive));
    }

    public record Count(int count) {}
    public record Strings(List<String> values) {}
    public record DefaultResult(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope) {}

    @Test
    public void validatesInputButKeepsOutputSerializationPolicyFree() throws Exception {
        var contract = inputs.forType(Count.class);
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertEquals(new Count(7), processor.process("{\"count\":7.0}", contract));
        for (String value : List.of("\"7\"", "7.1", "2147483648", "null")) {
            assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"count\":" + value + "}", contract));
        }
        var serializer = jsonCodec;
        assertEquals("{\"values\":[\"Pizza\",null]}", serializer.serialize(new Strings(java.util.Arrays.asList("Pizza", null))));
        assertEquals("{\"scope\":null}", serializer.serialize(new DefaultResult(null)));
    }
}
