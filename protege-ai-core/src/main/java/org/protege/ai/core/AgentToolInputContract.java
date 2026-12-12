package org.protege.ai.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;

import java.util.List;
import java.util.Objects;

/** A record type and validation schema prepared together by {@link AgentToolInputContractFactory}. */
public final class AgentToolInputContract<I extends Record> {

    private final Class<I> inputType;
    private final JsonNode inputSchema;
    private final JsonSchema validator;

    /** The factory transfers its exclusive schema snapshot and the validator compiled from it. */
    AgentToolInputContract(Class<I> inputType, JsonNode inputSchema, JsonSchema validator) {
        this.inputType = Objects.requireNonNull(inputType, "Input type must not be null");
        this.inputSchema = Objects.requireNonNull(inputSchema, "Input schema must not be null");
        this.validator = Objects.requireNonNull(validator, "Schema validator must not be null");
    }

    /** The only Java type this contract can prepare arguments for. */
    public Class<I> getInputType() {
        return inputType;
    }

    /** Returns an independent schema tree; caller mutations cannot change this contract or its validator. */
    public JsonNode getInputSchema() {
        return inputSchema.deepCopy();
    }

    /**
     * Validates the supplied input tree without modifying it, even when validation fails.
     * No defaults are applied: missing properties stay absent and explicit JSON nulls stay null.
     * This operation does not bind a DTO or invoke a tool.
     *
     * @param value the JSON input tree to validate
     * @return up to three sorted validation error messages; an empty list when the input is valid
     */
    public List<String> validate(JsonNode value) {
        return validator.validate(value).stream()
                .map(message -> message.getInstanceLocation() + ": " + message.getMessage())
                .sorted().limit(3).toList();
    }
}
