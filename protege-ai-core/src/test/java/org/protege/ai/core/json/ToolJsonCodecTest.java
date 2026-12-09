package org.protege.ai.core.json;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.Test;
import org.protege.ai.core.InvalidToolArgumentsException;
import org.protege.ai.core.ToolJsonCodec;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.Assert.*;

/** Exercises the public conversion API from outside its implementation package. */
public class ToolJsonCodecTest {
    public record Input(String query) {}
    public record Output(List<String> results) {}
    public record DecimalInput(
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "0.12345678901234567890123456789")
            BigDecimal amount) {}
    public record CheckedInput(String value) {
        public CheckedInput {
            if (value.equals("bad")) { throw new IllegalArgumentException("private constructor detail"); }
        }
    }
    public static class ReadOnceResult {
        int reads;
        public String getValue() {
            if (++reads > 1) { throw new IllegalStateException("Read twice"); }
            return "value";
        }
    }
    public static class BrokenResult {
        public String getValue() { throw new IllegalStateException("private serialization detail"); }
    }

    @Test
    public void convertsDeclaredClassesWithoutToolsPluginsOrRegistry() throws Exception {
        var codec = new ToolJsonCodec<>(Input.class, Output.class);
        assertEquals(new Input("Pizza"), codec.readArguments("{\"query\":\"Pizza\"}"));
        assertEquals("{\"results\":[\"Pizza\"]}", codec.writeResult(new Output(List.of("Pizza"))));
        assertSame(codec.schemas(), codec.schemas());
        assertTrue(codec.schemas().inputSchema().contains("query"));
        assertTrue(codec.schemas().outputSchema().contains("results"));
        assertFalse(codec.schemas().outputSchema().contains("query"));
    }

    @Test
    public void preservesDecimalDefaultPrecision() throws Exception {
        var codec = new ToolJsonCodec<>(DecimalInput.class, DecimalInput.class);
        var expected = new BigDecimal("0.12345678901234567890123456789");
        assertEquals(expected, codec.readArguments("{}").amount());
        var mapper = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
        var schema = mapper.readTree(codec.schemas().inputSchema());
        assertEquals(0, expected.compareTo(schema.at("/properties/amount/default").decimalValue()));
    }

    @Test
    public void validatesConstructorArgumentsAndOutputValues() {
        assertThrows(NullPointerException.class, () -> new ToolJsonCodec<>(null, String.class));
        assertThrows(NullPointerException.class, () -> new ToolJsonCodec<>(String.class, null));
        assertThrows(NullPointerException.class, () -> new ToolJsonCodec<>(String.class, String.class, null));
        var codec = new ToolJsonCodec<>(String.class, String.class);
        assertThrows(NullPointerException.class, () -> codec.writeResult(null));
        assertThrows(IllegalArgumentException.class, () -> new ToolJsonCodec<>(List.class, String.class));
    }

    @Test
    public void publicInputErrorsDoNotExposeConstructorMessages() {
        var codec = new ToolJsonCodec<>(CheckedInput.class, String.class);
        var error = assertThrows(InvalidToolArgumentsException.class,
                () -> codec.readArguments("{\"value\":\"bad\"}"));
        assertFalse(error.getMessage().contains("private constructor detail"));
        assertTrue(error.details().isEmpty());
    }

    @Test
    public void serializesOutputOnceAndReportsBindingFailureWithoutCheckedJacksonExceptions() {
        var codec = new ToolJsonCodec<>(String.class, ReadOnceResult.class);
        var result = new ReadOnceResult();
        assertEquals("{\"value\":\"value\"}", codec.writeResult(result));
        assertEquals(1, result.reads);
        var broken = new ToolJsonCodec<>(String.class, BrokenResult.class);
        var error = assertThrows(IllegalArgumentException.class, () -> broken.writeResult(new BrokenResult()));
        assertFalse(error.getMessage().contains("private serialization detail"));
    }
}
