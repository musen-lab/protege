package org.protege.ai.api;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/** A domain-neutral tool outcome. Serialization is separate from execution. */
public sealed interface AgentToolResult permits AgentToolResult.Success, AgentToolResult.Failed {

    String status();

    String message();

    record Success(String message) implements AgentToolResult {
        @Override
        public String status() {
            return "SUCCESS";
        }
    }

    record Failed(String status, String message) implements AgentToolResult {}

    static AgentToolResult success(String message) {
        return new Success(message);
    }

    static AgentToolResult failed(String status, String message) {
        return new Failed(status, message);
    }
}
