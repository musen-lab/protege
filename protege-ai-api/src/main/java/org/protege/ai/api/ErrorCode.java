package org.protege.ai.api;

/**
 * Standard error categories for failures reported by agent tools.
 *
 * <p>{@link AgentToolException} and {@link AgentToolResult} accepts
 * these values and exposes their enum names as error codes.
 */
public enum ErrorCode {
    /**
     * A requested entity or resource could not be found.
     */
    NOT_FOUND,
    /**
     * The supplied arguments are not valid for the operation.
     */
    INVALID_ARGUMENTS,
    /**
     * The tool failed to complete its operation.
     */
    TOOL_ERROR,
    /**
     * The operation conflicts with the current state of a resource.
     */
    CONFLICT,
    /**
     * Access to a required resource or operation was denied.
     */
    PERMISSION_DENIED,
    /**
     * The caller is not authorized to perform the operation.
     */
    UNAUTHORIZED,
    /**
     * The operation requires an authenticated caller.
     */
    UNAUTHENTICATED,
    /**
     * The requested operation is not supported.
     */
    UNSUPPORTED_OPERATION,
    /**
     * A required tool, service, or resource is unavailable.
     */
    UNAVAILABLE,
    /**
     * The operation did not complete within its allowed time.
     */
    TIMEOUT,
    /**
     * The operation exceeded an applicable request rate limit.
     */
    RATE_LIMIT_EXCEEDED,
    /**
     * An internal failure prevented the operation from completing.
     */
    INTERNAL_ERROR,
    /**
     * The operation was interrupted before completion.
     */
    INTERRUPTED,
    /**
     * The tool registry has been closed.
     */
    REGISTRY_CLOSED
}
