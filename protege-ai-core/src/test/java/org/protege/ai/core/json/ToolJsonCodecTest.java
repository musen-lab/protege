package org.protege.ai.core.json;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.Test;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ToolNullable;
import org.protege.ai.core.AgentToolResults;
import org.protege.ai.core.InvalidToolArgumentsException;
import org.protege.ai.core.AgentToolInputContract;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.Assert.*;

public class ToolJsonCodecTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContract.Factory inputs = new AgentToolInputContract.Factory(jsonMapper);
    public record Input(String query) {}
    public record Output(List<String> results) {}
    public record AnnotatedInput(@JsonProperty("q") @JsonPropertyDescription("Text to search") String query) {}
    public record AnnotatedOutput(@JsonProperty("matches") List<String> results) {}
    public record NestedOutput(AnnotatedOutput item, AnnotatedOutput[] array, List<AnnotatedOutput> list) {}
    public record OutputWithoutSchema(@JsonIgnore String internal,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "not-json") String value) {}
    public record DecimalInput(@JsonProperty(isRequired = OptBoolean.FALSE,
            defaultValue = "0.12345678901234567890123456789") BigDecimal amount) {}
    public record DefaultInput(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"fallback\"")
                               @ToolNullable String value) {}
    public record Count(int value) {}
    public enum Scope { DIRECT, ALL }
    public record EnumInput(Scope scope) {}
    public record CheckedInput(String value) {
        public CheckedInput {
            if ("bad".equals(value)) throw new IllegalArgumentException("private constructor detail");
        }
    }
    public static class ReadOnceResult {
        int reads;
        public String getValue() {
            if (++reads > 1) throw new IllegalStateException("Read twice");
            return "value";
        }
    }
    public static class BrokenResult {
        public String getValue() { throw new IllegalStateException("private serialization detail"); }
    }

    @Test
    public void roundTripsRecordsAndAnnotatedProperties() throws Exception {
        var codec = jsonCodec;
        var input = new Input("Pizza");
        assertEquals(input, codec.deserialize(codec.serialize(input), Input.class));
        var annotated = new AnnotatedInput("Pizza");
        assertEquals("{\"q\":\"Pizza\"}", codec.serialize(annotated));
        assertEquals(annotated, codec.deserialize(codec.serialize(annotated), AnnotatedInput.class));
        var schema = JsonMapper.builder().build().readTree(
                inputs.forType(AnnotatedInput.class).schemaJson());
        assertEquals("Text to search", schema.at("/properties/q/description").asText());
        assertFalse(schema.path("properties").has("query"));
        assertEquals(annotated, new AgentToolInputProcessor(codec).process(
                codec.serialize(annotated), inputs.forType(AnnotatedInput.class)));
    }

    @Test
    public void roundTripsNestedDtosArraysAndTypedCollections() throws Exception {
        var codec = jsonCodec;
        var item = new AnnotatedOutput(List.of("Pizza", "Pasta"));
        var original = new NestedOutput(item, new AnnotatedOutput[]{item}, List.of(item));
        String serialized = codec.serialize(original);
        var restored = codec.deserialize(serialized, NestedOutput.class);
        assertEquals(item, restored.item());
        assertArrayEquals(original.array(), restored.array());
        assertEquals(original.list(), restored.list());
        assertEquals(serialized, codec.serialize(restored));
        var json = JsonMapper.builder().build().readTree(codec.serialize(AgentToolResult.success(original)));
        assertEquals("Pizza", json.at("/payload/item/matches/0").asText());
        assertEquals(json.at("/payload/item"), json.at("/payload/array/0"));
        assertEquals(json.at("/payload/item"), json.at("/payload/list/0"));
        assertFalse(json.at("/payload/item").has("results"));
    }

    @Test
    public void serializesCurrentSuccessAndFailurePayloadsWithoutOldEnvelope() throws Exception {
        var codec = jsonCodec;
        var mapper = JsonMapper.builder().build();
        var success = mapper.readTree(codec.serialize(AgentToolResult.success(new Output(List.of("Pizza")))));
        assertEquals(1, success.size());
        assertEquals("Pizza", success.at("/payload/results/0").asText());
        var failure = mapper.readTree(codec.serialize(AgentToolResults.invalidInput("Provide a query.")));
        assertEquals(1, failure.size());
        assertEquals("INVALID_INPUT", failure.at("/payload/errorCode").asText());
        assertEquals("Provide a query.", failure.at("/payload/errorMessage").asText());
        assertEquals("{\"payload\":null}", codec.serialize(AgentToolResult.failed(null)));
    }

    @Test
    public void rejectsMalformedJsonAndWrongTypesWithSafeMessages() {
        var codec = jsonCodec;
        for (String json : List.of("", "not json", "{} {}", "[]", "{\"query\":42}",
                "{\"query\":\"first\",\"query\":\"second\"}", "{\"query\":\"Pizza\",\"extra\":true}")) {
            assertThrows(json, IllegalArgumentException.class, () -> codec.deserialize(json, Input.class));
        }
        assertThrows(IllegalArgumentException.class, () -> codec.deserialize("{\"value\":\"7\"}", Count.class));
        assertThrows(IllegalArgumentException.class, () -> codec.deserialize("{\"value\":null}", Count.class));
        assertThrows(IllegalArgumentException.class, () -> codec.deserialize("{\"scope\":0}", EnumInput.class));
        var error = assertThrows(IllegalArgumentException.class,
                () -> codec.deserialize("{\"value\":\"bad\"}", CheckedInput.class));
        assertFalse(error.getMessage().contains("private constructor detail"));
        assertThrows(NullPointerException.class, () -> codec.deserialize(null, Input.class));
        assertThrows(NullPointerException.class, () -> codec.deserialize("{}", null));
    }

    @Test
    public void defaultsAndToolValidationRemainSeparateFromDtoBinding() throws Exception {
        var codec = jsonCodec;
        assertNull(codec.deserialize("{}", DefaultInput.class).value());
        var contract = inputs.forType(DefaultInput.class);
        var processor = new AgentToolInputProcessor(codec);
        assertEquals("fallback", processor.process("{}", contract).value());
        assertNull(processor.process("{\"value\":null}", contract).value());
        assertEquals(new Count(7), codec.deserialize("{\"value\":7.0}", Count.class));
        assertThrows(InvalidToolArgumentsException.class,
                () -> processor.process("{\"value\":7.1}", inputs.forType(Count.class)));
        assertEquals("{\"value\":null}", codec.serialize(new OutputWithoutSchema("private", null)));
    }

    @Test
    public void decimalsAndNullValuesKeepTheirExistingRepresentation() throws Exception {
        var codec = jsonCodec;
        var expected = new BigDecimal("0.12345678901234567890123456789");
        assertEquals(expected, new AgentToolInputProcessor(codec).process(
                "{}", inputs.forType(DecimalInput.class)).amount());
        var value = new DecimalInput(expected);
        assertEquals(value, codec.deserialize(codec.serialize(value), DecimalInput.class));
        var mapper = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
        var schema = mapper.readTree(inputs.forType(DecimalInput.class).schemaJson());
        assertEquals(0, expected.compareTo(schema.at("/properties/amount/default").decimalValue()));
        assertEquals("null", codec.serialize(null));
        assertNull(codec.deserialize("null", Input.class));
        assertEquals("{\"results\":null}", codec.serialize(new Output(null)));
    }

    @Test
    public void argumentBindingStillHidesConstructorFailureDetails() {
        var processor = new AgentToolInputProcessor(jsonCodec);
        var contract = inputs.forType(CheckedInput.class);
        var error = assertThrows(InvalidToolArgumentsException.class,
                () -> processor.process("{\"value\":\"bad\"}", contract));
        assertFalse(error.getMessage().contains("private constructor detail"));
        assertThrows(NoSuchMethodException.class, () -> InvalidToolArgumentsException.class.getMethod("details"));
    }

    @Test
    public void serializesOnceAndReportsGenuineSerializationFailures() {
        var codec = jsonCodec;
        var result = new ReadOnceResult();
        assertEquals("{\"value\":\"value\"}", codec.serialize(result));
        assertEquals(1, result.reads);
        var error = assertThrows(IllegalArgumentException.class, () -> codec.serialize(new BrokenResult()));
        assertFalse(error.getMessage().contains("private serialization detail"));
    }
}
