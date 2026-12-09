package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.ToolNullable;

import java.util.List;

import static org.junit.Assert.*;

public class AgentToolValidationTest {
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
    public void rejectsInvalidDeclarationsAtCodecConstruction() {
        for (Class<?> input : List.of(RequiredDefault.class, OptionalWithoutValue.class, BadJson.class,
                BadEnum.class, BadNull.class, BadNumber.class, NullablePrimitive.class, RecursiveDefault.class)) {
            assertThrows(input.getName(), IllegalArgumentException.class, () -> new ToolJsonCodec<>(input, String.class));
        }
    }

    @Test
    public void schemasAdvertiseOptionalDefaultAndNullRules() throws Exception {
        var codec = new ToolJsonCodec<>(Search.class, String.class);
        var schema = new ObjectMapper().readTree(codec.schemas().inputSchema());
        assertEquals("[\"label\"]", schema.get("required").toString());
        assertEquals("ALL", schema.at("/properties/scope/default").asText());
        assertTrue(schema.at("/properties/note/type").toString().contains("null"));
    }

    @Test
    public void loadsSchemaResourcesEvenWhenTheCallerCannotSeeThem() throws Exception {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(new ClassLoader(null) {});
            var codec = new ToolJsonCodec<>(Search.class, String.class);
            assertEquals(new Search("Pizza", Scope.ALL, null), codec.readArguments("{\"label\":\"Pizza\"}"));
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    @Test
    public void appliesDefaultsAndRejectsMalformedOrMismatchedInput() throws Exception {
        var codec = new ToolJsonCodec<>(Search.class, String.class);
        assertEquals(new Search("Pizza", Scope.ALL, null), codec.readArguments("{\"label\":\"Pizza\"}"));
        assertEquals(new Search("Pizza", Scope.DIRECT, null),
                codec.readArguments("{\"label\":\"Pizza\",\"scope\":\"DIRECT\",\"note\":null}"));
        assertThrows(InvalidToolArgumentsException.class, () -> codec.readArguments(null));
        for (String input : List.of("", "not json", "null", "{}", "{\"label\":null}",
                "{\"label\":42}", "{\"label\":\"Pizza\",\"scope\":null}",
                "{\"label\":\"Pizza\",\"scope\":\"WRONG\"}",
                "{\"label\":\"Pizza\",\"extra\":true}",
                "{\"label\":\"Pizza\",\"label\":\"Other\"}", "{\"label\":\"Pizza\"} {}")) {
            assertThrows(input, InvalidToolArgumentsException.class, () -> codec.readArguments(input));
        }
        var error = assertThrows(InvalidToolArgumentsException.class, () -> codec.readArguments("{\"label\":null}"));
        assertFalse(error.details().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> error.details().clear());
    }

    public record Child(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "3") int count) {}
    public record Parent(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[{}]") List<Child> children) {}

    @Test
    public void defaultsAreNotSharedAcrossConversions() throws Exception {
        var codec = new ToolJsonCodec<>(Parent.class, Parent.class);
        var first = codec.readArguments("{}");
        first.children().clear();
        assertEquals(List.of(new Child(3)), codec.readArguments("{}").children());
    }

    public record Count(int count) {}
    public record Strings(List<String> values) {}
    public record DefaultResult(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope) {}

    @Test
    public void validatesNumericInputAndDoesNotRepairInvalidOutput() throws Exception {
        var codec = new ToolJsonCodec<>(Count.class, Strings.class);
        assertEquals(new Count(7), codec.readArguments("{\"count\":7.0}"));
        for (String value : List.of("\"7\"", "7.1", "2147483648", "null")) {
            assertThrows(InvalidToolArgumentsException.class, () -> codec.readArguments("{\"count\":" + value + "}"));
        }
        assertEquals("{\"values\":[\"Pizza\"]}", codec.writeResult(new Strings(List.of("Pizza"))));
        assertThrows(IllegalArgumentException.class, () -> codec.writeResult(new Strings(java.util.Arrays.asList("Pizza", null))));
        var defaults = new ToolJsonCodec<>(String.class, DefaultResult.class);
        assertThrows(IllegalArgumentException.class, () -> defaults.writeResult(new DefaultResult(null)));
    }
}
