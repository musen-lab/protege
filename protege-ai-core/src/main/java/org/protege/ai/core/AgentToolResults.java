package org.protege.ai.core;

import org.protege.ai.api.AgentToolResult;

public final class AgentToolResults {

    private AgentToolResults() {}

    public record SuccessPayload(String message) {}

    public record ErrorPayload(String errorCode, String errorMessage) {}

    public static AgentToolResult<SuccessPayload> success(String message) {
        return AgentToolResult.success(new SuccessPayload(message));
    }

    public static AgentToolResult<ErrorPayload> invalidInput(String errorMessage) {
        return failed("INVALID_INPUT", errorMessage);
    }

    public static AgentToolResult<ErrorPayload> notFound(String message) {
        return failed("NOT_FOUND", message);
    }

    public static AgentToolResult<ErrorPayload> ambiguousInput(String message) {
        return failed("AMBIGUOUS_INPUT", message);
    }

    public static AgentToolResult<ErrorPayload> conflict(String message) {
        return failed("CONFLICT", message);
    }

    public static AgentToolResult<ErrorPayload> permissionDenied(String message) {
        return failed("PERMISSION_DENIED", message);
    }

    public static AgentToolResult<ErrorPayload> unauthenticated(String message) {
        return failed("UNAUTHENTICATED", message);
    }

    public static AgentToolResult<ErrorPayload> unsupportedOperation(String message) {
        return failed("UNSUPPORTED_OPERATION", message);
    }

    public static AgentToolResult<ErrorPayload> unavailable(String message) {
        return failed("UNAVAILABLE", message);
    }

    public static AgentToolResult<ErrorPayload> timeout(String message) {
        return failed("TIMEOUT", message);
    }

    public static AgentToolResult<ErrorPayload> rateLimited(String message) {
        return failed("RATE_LIMITED", message);
    }

    public static AgentToolResult<ErrorPayload> internalError(String message) {
        return failed("INTERNAL_ERROR", message);
    }

    public static AgentToolResult<ErrorPayload> failed(String errorCode, String errorMessage) {
        return AgentToolResult.failed(new ErrorPayload(errorCode, errorMessage));
    }
}
