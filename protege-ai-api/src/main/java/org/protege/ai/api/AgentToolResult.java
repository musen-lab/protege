package org.protege.ai.api;

public sealed interface AgentToolResult permits AgentToolResult.Success, AgentToolResult.Failed {

    String status();

    String message();

    default String asText() {
        return "status: %s\nmessage:\n%s".formatted(status(), message());
    }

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
