package org.protege.ai.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.jsonldjava.shaded.com.google.common.collect.ImmutableList;
import com.networknt.schema.JsonSchema;

import javax.annotation.Nonnull;
import java.util.List;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * A tool input definition pairing a Java record type with its JSON schema and
 * compiled validator.
 *
 * <p>{@link AgentToolInputContractFactory} prepares these together so callers can
 * describe and validate arguments against the schema for the intended input type.
 * The contract validates JSON values; {@link AgentToolInputProcessor} binds them
 * to input records.
 *
 * @param <I> the tool's input record type
 */
public final class AgentToolInputContract<I extends Record> {

    private final Class<I> inputType;
    private final JsonNode inputSchema;
    private final JsonSchema validator;

    /**
     * Takes ownership of the factory's exclusive schema snapshot and its compiled validator.
     */
    AgentToolInputContract(@Nonnull Class<I> inputType,
                           @Nonnull JsonNode inputSchema,
                           @Nonnull JsonSchema validator) {
        this.inputType = checkNotNull(inputType, "Input type must not be null");
        this.inputSchema = checkNotNull(inputSchema, "Input schema must not be null");
        this.validator = checkNotNull(validator, "Schema validator must not be null");
    }

    /**
     * Identifies the Java record type to use when binding arguments validated by this contract.
     *
     * @return the input record class
     */
    public Class<I> getInputType() {
        return inputType;
    }

    /**
     * Provides the JSON schema describing this tool's arguments for callers or adapters.
     *
     * @return an independent schema tree whose modification does not affect this contract
     *         or its validator
     */
    public JsonNode getInputSchema() {
        return inputSchema.deepCopy();
    }

    /**
     * Checks a JSON value against this contract's schema and reports argument errors.
     *
     * <p>Validation does not modify the supplied tree, even when it fails. No defaults
     * are applied: missing properties stay absent and explicit JSON nulls stay null.
     * This operation does not bind an input record or invoke a tool.
     *
     * @param value the JSON input tree to validate
     * @return an immutable list of sorted validation error messages; empty when the input is valid
     */
    public List<String> validate(JsonNode value) {
        return validator.validate(value).stream()
                .map(message -> message.getInstanceLocation() + ": " + message.getMessage())
                .sorted()
                .collect(ImmutableList.toImmutableList());
    }
}
