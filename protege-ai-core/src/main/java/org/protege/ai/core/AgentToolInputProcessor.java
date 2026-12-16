package org.protege.ai.core;

import com.fasterxml.jackson.databind.JsonNode;

import javax.annotation.Nonnull;
import java.io.IOException;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * An argument processor that converts JSON into a tool's input record after
 * validating it against the tool's input contract.
 *
 * <p>Parsing, schema validation, and binding failures are reported as
 * {@link InvalidToolArgumentsException} with messages suitable for callers.
 * No contract or per-call input is retained between calls.
 */
public final class AgentToolInputProcessor {

    private final ToolJsonCodec codec;

    /**
     * Creates a processor using the supplied codec for JSON parsing and record binding.
     *
     * @param codec the JSON codec used to prepare tool arguments
     * @throws NullPointerException if {@code codec} is null
     */
    public AgentToolInputProcessor(@Nonnull ToolJsonCodec codec) {
        this.codec = checkNotNull(codec, "JSON codec must not be null");
    }

    /**
     * Parses JSON arguments, validates them against the supplied contract, and binds
     * them to the contract's input record type.
     *
     * <p>Schema validation runs before binding and does not apply defaults or modify
     * the parsed input. The tool itself is not invoked.
     *
     * @param <I> the input record type declared by the contract
     * @param inputJson the tool arguments as JSON
     * @param contract the schema and record type used to prepare the arguments
     * @return the bound input record, or null if the contract and codec accept JSON null
     * @throws InvalidToolArgumentsException if the input is null, cannot be parsed,
     *         fails schema validation, or cannot be bound to the input record
     * @throws NullPointerException if {@code contract} is null
     */
    public <I extends Record> I process(String inputJson, AgentToolInputContract<I> contract)
            throws InvalidToolArgumentsException {
        checkNotNull(contract, "Input contract must not be null");
        if (inputJson == null) throw new InvalidToolArgumentsException("Tool input must not be null");
        try {
            JsonNode value = codec.readTree(inputJson);
            if (value.isMissingNode()) {
                throw new InvalidToolArgumentsException("Tool arguments must contain a JSON value");
            }
            var errors = contract.validate(value);
            if (!errors.isEmpty()) {
                throw new InvalidToolArgumentsException("Invalid tool arguments: " + String.join("; ", errors));
            }
            return codec.bind(value, contract.getInputType());
        } catch (IOException e) {
            throw new InvalidToolArgumentsException("Arguments must be valid JSON matching the tool's declared input schema");
        }
    }
}
