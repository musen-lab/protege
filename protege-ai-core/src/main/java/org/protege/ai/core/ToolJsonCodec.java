package org.protege.ai.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;

import java.io.IOException;
import java.util.Objects;

/** Converts Java DTO instances and JSON using injected immutable views, without schema or OWL policy. */
public final class ToolJsonCodec {
    private final ObjectWriter writer;
    private final ObjectReader reader;

    /** Supply views from a fully configured mapper; do not mutate their underlying factory afterward. */
    public ToolJsonCodec(ObjectReader reader, ObjectWriter writer) {
        this.reader = Objects.requireNonNull(reader, "JSON reader must not be null");
        this.writer = Objects.requireNonNull(writer, "JSON writer must not be null");
    }

    /** Serializes ordinary DTOs, including null, using their Jackson annotations. */
    public String serialize(Object value) {
        try {
            return writer.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Java value could not be serialized as JSON", e);
        }
    }

    /**
     * Binds JSON to the requested type. Does not apply tool defaults or validate a schema.
     * Use a concrete DTO record containing typed collections rather than a raw collection class.
     * JSON null binds to null for reference types.
     */
    public <T> T deserialize(String json, Class<T> type) {
        Objects.requireNonNull(json, "JSON must not be null");
        Objects.requireNonNull(type, "DTO type must not be null");
        try {
            return bind(readTree(json), type);
        } catch (IOException e) {
            throw new IllegalArgumentException("JSON could not be deserialized as the requested Java type", e);
        }
    }

    // The input processor coordinates contract validation/defaults and translates binding errors safely.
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
