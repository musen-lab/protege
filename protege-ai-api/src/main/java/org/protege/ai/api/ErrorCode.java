package org.protege.ai.api;

/** Tool outcome categories reported through AgentToolResult. */
public enum ErrorCode {
    NOT_FOUND,
    INVALID_ARGUMENTS,
    TOOL_ERROR,
    CONFLICT,
    PERMISSION_DENIED,
    UNAUTHORIZED,
    UNAUTHENTICATED,
    UNSUPPORTED_OPERATION,
    UNAVAILABLE,
    TIMEOUT,
    RATE_LIMIT_EXCEEDED,
    INTERNAL_ERROR,
    INTERRUPTED,
    REGISTRY_CLOSED
}
