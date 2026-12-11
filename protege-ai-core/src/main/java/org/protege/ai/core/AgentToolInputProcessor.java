package org.protege.ai.core;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.Objects;

/** Stateless JSON parsing, nonmutating contract validation and DTO binding with safe argument errors. */
public final class AgentToolInputProcessor {

    private final ToolJsonCodec codec;

    public AgentToolInputProcessor(ToolJsonCodec codec) {
        this.codec = Objects.requireNonNull(codec, "JSON codec must not be null");
    }

    /** Processes one input using its supplied contract; no contract or per-call state is retained. */
    public <I extends Record> I process(String inputJson, AgentToolInputContract<I> contract)
            throws InvalidToolArgumentsException {
        Objects.requireNonNull(contract, "Input contract must not be null");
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
