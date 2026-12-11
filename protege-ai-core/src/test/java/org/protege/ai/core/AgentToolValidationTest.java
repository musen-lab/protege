package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.ToolNullable;

import java.util.List;

import static org.junit.Assert.*;

public class AgentToolValidationTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContract.Factory inputs = new AgentToolInputContract.Factory(jsonMapper);
    public enum Scope { DIRECT, ALL }
    public record Search(String label,
                         @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope,
                         @JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String note) {}
    public record RequiredDefault(@JsonProperty(isRequired = OptBoolean.TRUE, defaultValue = "\"ALL\"") Scope scope) {}
    public record OptionalWithoutValue(@JsonProperty(isRequired = OptBoolean.FALSE) String text) {}
    public record BadJson(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "ALL") Scope scope) {}
    public record BadEnum(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"WRONG\"") Scope scope) {}
    public record BadNull(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "null") String text) {}
    public record BadNumber(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "2147483648") int count) {}
    public record NullablePrimitive(@ToolNullable int count) {}
    public record RecursiveDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "{}") RecursiveDefault next) {}

    @Test
    public void rejectsInvalidDeclarationsWhenPreparingAnInputContract() {
        for (Class<? extends Record> input : List.<Class<? extends Record>>of(RequiredDefault.class,
                OptionalWithoutValue.class, BadJson.class, BadEnum.class, BadNull.class, BadNumber.class,
                NullablePrimitive.class, RecursiveDefault.class)) {
            assertThrows(input.getName(), IllegalArgumentException.class, () -> inputs.forType(input));
        }
        assertThrows(NullPointerException.class, () -> inputs.forType(null));
        assertThrows(IllegalArgumentException.class, () -> inputs.forType(Record.class));
        assertThrows(IllegalArgumentException.class, () -> new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper()).generateInputSchema(String.class));
    }

    @Test
    public void schemasAdvertiseOptionalDefaultAndNullRules() throws Exception {
        var schema = new ObjectMapper().readTree(new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper()).generateInputSchema(Search.class));
        assertEquals("[\"label\"]", schema.get("required").toString());
        assertEquals("ALL", schema.at("/properties/scope/default").asText());
        assertTrue(schema.at("/properties/note/type").toString().contains("null"));
    }

    @Test
    public void loadsSchemaResourcesEvenWhenTheCallerCannotSeeThem() throws Exception {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(new ClassLoader(null) {});
            var localMapper = ToolJsonConfiguration.createJsonMapper();
            var factory = new AgentToolInputContract.Factory(localMapper);
            var localCodec = new ToolJsonCodec(localMapper.reader(), localMapper.writer());
            var contract = factory.forType(Search.class);
            var processor = new AgentToolInputProcessor(localCodec);
            assertEquals(new Search("Pizza", Scope.ALL, null), processor.process("{\"label\":\"Pizza\"}", contract));
        } finally { thread.setContextClassLoader(previous); }
    }

    @Test
    public void appliesDefaultsAndRejectsMalformedOrMismatchedInput() throws Exception {
        var contract = inputs.forType(Search.class);
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertEquals(new Search("Pizza", Scope.ALL, null), processor.process("{\"label\":\"Pizza\"}", contract));
        assertEquals(new Search("Pizza", Scope.DIRECT, null),
                processor.process("{\"label\":\"Pizza\",\"scope\":\"DIRECT\",\"note\":null}", contract));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process(null, contract));
        for (String input : List.of("", "not json", "null", "{}", "{\"label\":null}",
                "{\"label\":42}", "{\"label\":\"Pizza\",\"scope\":null}",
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
    public void defaultsAreNotSharedAcrossCalls() throws Exception {
        var contract = inputs.forType(Parent.class);
        var processor = new AgentToolInputProcessor(jsonCodec);
        processor.process("{}", contract).children().clear();
        assertEquals(List.of(new Child(3)), processor.process("{}", contract).children());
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
