package org.protege.ai.api;

/**
 * The outcome of a tool operation, expressed as a status and a message.
 *
 * <p>Use {@link Success} for a successful outcome and {@link Failed} for a failure
 * with a caller-supplied status. {@link #asText()} formats either outcome as text.
 */
public sealed interface AgentToolResult permits AgentToolResult.Success, AgentToolResult.Failed {

    /**
     * Identifies the outcome category so callers can distinguish success from failure.
     *
     * @return {@code SUCCESS} for a successful result, or the supplied failure status
     */
    String status();

    /**
     * Provides the operation's response or an explanation of its failure.
     *
     * @return the result message
     */
    String message();

    /**
     * Formats this outcome as text with labeled status and message sections.
     *
     * @return the status followed by the message, separated by line breaks
     */
    default String asText() {
        return "status: %s\nmessage:\n%s".formatted(status(), message());
    }

    /**
     * A successful tool outcome with a response message.
     *
     * @param message the operation's response
     */
    record Success(String message) implements AgentToolResult {
        /**
         * Identifies this result as a successful outcome.
         *
         * @return {@code SUCCESS}
         */
        @Override
        public String status() {
            return "SUCCESS";
        }
    }

    /**
     * A failed tool outcome with a status describing the failure category.
     *
     * @param status the failure category
     * @param message an explanation of the failure
     */
    record Failed(String status, String message) implements AgentToolResult {

        /**
         * Creates a failed outcome using the error code's name as its status.
         *
         * @param errorCode the failure category
         * @param message an explanation of the failure
         */
        public Failed(ErrorCode errorCode, String message) {
            this(errorCode.name(), message);
        }
    }

    /**
     * Creates a successful result containing the operation's response.
     *
     * @param message the operation's response
     * @return a result with status {@code SUCCESS}
     */
    static AgentToolResult success(String message) {
        return new Success(message);
    }

    /**
     * Creates a failure result with a category and an explanation for the caller.
     *
     * @param status the failure category
     * @param message an explanation of the failure
     * @return a result containing the supplied status and message
     */
    static AgentToolResult failed(String status, String message) {
        return new Failed(status, message);
    }

    /**
     * Creates a failure result using the error code's name as its status.
     *
     * @param errorCode the failure category
     * @param message an explanation of the failure
     * @return a result containing the error code's name and the supplied message
     */
    static AgentToolResult failed(ErrorCode errorCode, String message) {
        return new Failed(errorCode, message);
    }
}
