package org.protege.ai.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;

import java.util.List;

public final class AgentToolInputContract<I extends Record> {

    private final Class<I> inputType;
    private final String inputSchema;
    private final JsonSchema validator;

    public AgentToolInputContract(Class<I> inputType, String inputSchema, JsonSchema validator) {
        this.inputType = inputType;
        this.inputSchema = inputSchema;
        this.validator = validator;
    }

    /** The only Java type this contract can prepare arguments for. */
    public Class<I> getInputType() {
        return inputType;
    }

    /** Returns a JSON description, never the owned mutable schema tree. */
    public String getInputSchema() {
        return inputSchema;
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
