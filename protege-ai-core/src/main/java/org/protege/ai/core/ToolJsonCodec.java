package org.protege.ai.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;

import javax.annotation.Nonnull;
import java.io.IOException;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * A JSON codec for converting Java data objects to JSON and binding JSON to Java types.
 *
 * <p>The supplied Jackson reader and writer define the mapping rules. This codec
 * does not validate tool schemas or resolve OWL objects; use
 * {@link AgentToolInputProcessor} when preparing arguments against a tool's contract.
 */
public final class ToolJsonCodec {

    private final ObjectWriter writer;
    private final ObjectReader reader;

    /**
     * Creates a codec using immutable reader and writer views from a configured mapper.
     *
     * <p>Finish configuring the mapper before creating these views, and do not mutate
     * their underlying factory afterward.
     *
     * @param reader the JSON reader used for parsing and binding
     * @param writer the JSON writer used for serialization
     * @throws NullPointerException if either argument is null
     */
    public ToolJsonCodec(@Nonnull ObjectReader reader, @Nonnull ObjectWriter writer) {
        this.reader = checkNotNull(reader, "JSON reader must not be null");
        this.writer = checkNotNull(writer, "JSON writer must not be null");
    }

    /**
     * Converts a Java value to JSON using the writer's configuration and Jackson annotations.
     *
     * @param value the non-null value to serialize
     * @return the serialized JSON text
     * @throws NullPointerException if {@code value} is null
     * @throws IllegalArgumentException if the value cannot be serialized
     */
    public String serialize(@Nonnull Object value) {
        checkNotNull(value, "Value must not be null");
        try {
            return writer.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Java value could not be serialized as JSON", e);
        }
    }

    /**
     * Parses JSON and binds its value to the requested Java type.
     *
     * <p>This method does not apply tool defaults or validate a schema. Use a concrete
     * record containing typed collections rather than a raw collection class so the
     * reader can determine element types. JSON null binds to null for reference types.
     *
     * @param <T> the Java type to create
     * @param json the JSON text to parse
     * @param type the target Java class
     * @return the bound value, or null for JSON null when the target type permits it
     * @throws NullPointerException if {@code json} or {@code type} is null
     * @throws IllegalArgumentException if the JSON cannot be parsed or bound to the target type
     */
    public <T> T deserialize(@Nonnull String json, @Nonnull Class<T> type) {
        checkNotNull(json, "JSON must not be null");
        checkNotNull(type, "DTO type must not be null");
        try {
            return bind(readTree(json), type);
        } catch (IOException e) {
            throw new IllegalArgumentException("JSON could not be deserialized as the requested Java type", e);
        }
    }

    // The input processor coordinates contract validation and translates binding errors safely.
    JsonNode readTree(String json) throws IOException {
        JsonNode value = reader.forType(JsonNode.class).readValue(json);
        if (value == null || value.isMissingNode()) {
            throw new IOException("JSON must contain a value");
        }
        return value;
    }

    <T> T bind(JsonNode value, Class<T> type) throws IOException {
        return reader.forType(type).readValue(value);
    }
}
