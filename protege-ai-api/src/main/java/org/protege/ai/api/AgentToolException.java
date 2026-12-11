package org.protege.ai.api;

import java.util.Objects;

/**
 * Legacy exception retained for existing callers. New tools return
 * AgentToolResult.Failed for expected problems instead.
 *
 * @deprecated Return AgentToolResult.Failed for expected execution problems.
 */
@Deprecated
public final class AgentToolException extends Exception {
    private final String code;

    public AgentToolException(String code, String message) {
        super(Objects.requireNonNull(message));
        this.code = Objects.requireNonNull(code);
        if (code.isBlank() || message.isBlank()) {
            throw new IllegalArgumentException("Tool error code and message must not be blank");
        }
    }

    public String code() {
        return code;
    }
}
