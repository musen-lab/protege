package org.protege.ai.api;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/** A domain-neutral tool outcome. Serialization is separate from execution. */
public sealed interface AgentToolResult<T> permits AgentToolResult.Success, AgentToolResult.Failed {

    T payload();

    record Success<T>(T payload) implements AgentToolResult<T> {}

    record Failed<T>(T payload) implements AgentToolResult<T> {}

    static <T> AgentToolResult<T> success(T payload) {
        return new Success<>(payload);
    }

    static <T> AgentToolResult<T> failed(T payload) {
        return new Failed<>(payload);
    }
}
