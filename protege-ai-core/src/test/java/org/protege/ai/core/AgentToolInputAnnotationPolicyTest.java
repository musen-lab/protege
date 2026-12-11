package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.ToolNullable;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;

import static org.junit.Assert.*;

public class AgentToolInputAnnotationPolicyTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContract.Factory inputs = new AgentToolInputContract.Factory(jsonMapper);
    public enum Scope { @JsonProperty("direct") DIRECT, ALL }

    @JsonClassDescription("Search input")
    public record SearchInput(
            @JsonProperty(value = "q", isRequired = OptBoolean.TRUE)
            @JsonPropertyDescription("Label to find") String query,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope,
            @JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String note,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[]") List<@ToolNullable String> labels) {}

    public record Requiredness(
            @JsonProperty(required = false) String legacy,
            @JsonProperty(isRequired = OptBoolean.DEFAULT) String defaultChoice,
            @JsonProperty(isRequired = OptBoolean.TRUE) String explicit,
            @JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String optional) {}
    public record Metadata(@JsonProperty(value = "renamed", namespace = "urn:test", index = 7) String value) {}
    public record Automatic(@JsonProperty(access = JsonProperty.Access.AUTO) String value) {}
    public record ReadOnly(@JsonProperty(access = JsonProperty.Access.READ_ONLY) String value) {}
    public record WriteOnly(@JsonProperty(access = JsonProperty.Access.WRITE_ONLY) String value) {}
    public record ReadWrite(@JsonProperty(access = JsonProperty.Access.READ_WRITE) String value) {}
    public record Ignored(@JsonIgnore String value) {}
    public record Aliased(@JsonAlias("other") String value) {}
    public record Formatted(@JsonFormat String value) {}

    @JacksonAnnotationsInside
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
    public @interface Wrapped {}
    public record Bundled(@Wrapped String value) {}
    public record CollectionsInput(@ToolNullable List<String> nullableList,
                                   List<@ToolNullable String> nullableItems) {}

    @Test
    public void supportedAnnotationsDescribeNamesDescriptionsEnumsAndDefaults() throws Exception {
        var contract = inputs.forType(SearchInput.class);
        var mapper = new ObjectMapper();
        var schema = mapper.readTree(contract.schemaJson());
        assertEquals("Search input", schema.path("description").asText());
        assertEquals("Label to find", schema.at("/properties/q/description").asText());
        assertFalse(schema.path("properties").has("query"));
        assertEquals("ALL", schema.at("/properties/scope/default").asText());
        assertEquals("[\"q\"]", schema.path("required").toString());
        var codec = jsonCodec;
        var processor = new AgentToolInputProcessor(codec);
        assertEquals(new SearchInput("Pizza", Scope.ALL, null, List.of()),
                processor.process("{\"q\":\"Pizza\"}", contract));
        assertEquals(new SearchInput("Pizza", Scope.DIRECT, null, List.of()),
                processor.process("{\"q\":\"Pizza\",\"scope\":\"direct\"}", contract));
        var directlyBound = codec.deserialize("{\"q\":\"Pizza\"}", SearchInput.class);
        assertEquals("Pizza", directlyBound.query());
        assertNull(directlyBound.scope());
        assertNull(directlyBound.labels());
        var serialized = mapper.readTree(codec.serialize(new SearchInput("Pizza", Scope.DIRECT, null, List.of())));
        assertEquals("Pizza", serialized.path("q").asText());
        assertEquals("direct", serialized.path("scope").asText());
        assertFalse(serialized.has("description"));
    }

    @Test
    public void onlyExplicitIsRequiredFalseMakesAPropertyOptional() throws Exception {
        var schema = new ObjectMapper().readTree(inputs.forType(Requiredness.class).schemaJson());
        String required = schema.path("required").toString();
        for (String name : List.of("legacy", "defaultChoice", "explicit")) {
            assertTrue(required, required.contains("\"" + name + "\""));
        }
        assertFalse(required, required.contains("\"optional\""));
    }

    @Test
    public void otherJsonPropertyMetadataIsAcceptedWithoutChangingTheJsonName() throws Exception {
        var contract = inputs.forType(Metadata.class);
        var mapper = new ObjectMapper();
        assertTrue(mapper.readTree(contract.schemaJson()).path("properties").has("renamed"));
        assertTrue(contract.applyDefaultsAndValidate(mapper.readTree("{\"renamed\":\"value\"}")).isEmpty());
        assertEquals("{\"renamed\":\"value\"}", jsonCodec.serialize(new Metadata("value")));
    }

    @Test
    public void everyNonAutomaticAccessOverrideIsRejected() {
        var generator = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper());
        assertNotNull(generator.generateInputSchema(Automatic.class));
        for (Class<?> type : List.of(ReadOnly.class, WriteOnly.class, ReadWrite.class)) {
            assertTrue(assertThrows(IllegalArgumentException.class,
                    () -> generator.generateInputSchema(type)).getMessage().contains("access rules"));
        }
    }

    @Test
    public void otherJacksonAnnotationsAndCustomJacksonBundlesAreRejected() {
        var generator = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper());
        for (Class<?> type : List.of(Ignored.class, Aliased.class, Formatted.class, Bundled.class)) {
            assertThrows(type.getName(), IllegalArgumentException.class, () -> generator.generateInputSchema(type));
        }
        // Generic DTO binding is not governed by the tool-input schema annotation allowlist.
        assertEquals(new Aliased("value"), jsonCodec.deserialize("{\"other\":\"value\"}", Aliased.class));
    }

    @Test
    public void containerAndItemNullabilityAreDistinctAndDoNotMakeFieldsOptional() throws Exception {
        var processor = new AgentToolInputProcessor(jsonCodec);
        var contract = inputs.forType(CollectionsInput.class);
        var value = processor.process("{\"nullableList\":null,\"nullableItems\":[null]}", contract);
        assertNull(value.nullableList());
        assertEquals(1, value.nullableItems().size());
        assertNull(value.nullableItems().getFirst());
        for (String invalid : List.of("{\"nullableItems\":[]}",
                "{\"nullableList\":[],\"nullableItems\":null}",
                "{\"nullableList\":[null],\"nullableItems\":[]}")) {
            assertThrows(InvalidToolArgumentsException.class, () -> processor.process(invalid, contract));
        }
    }
}
