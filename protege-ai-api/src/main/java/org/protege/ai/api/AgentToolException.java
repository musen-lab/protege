package org.protege.ai.api;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * A tool execution failure with an error code and an explanatory message.
 *
 * <p>The code identifies the failure category, while the message describes the
 * problem for the caller. Codes may use {@link ErrorCode} names or custom strings.
 */
public class AgentToolException extends Exception {

    /**
     * The standard or custom code identifying this failure's category.
     */
    private final String errorCode;

    /**
     * Describes a tool failure using a standard error category.
     *
     * @param errorCode the category whose enum name becomes the error code
     * @param message an explanation safe to show the caller
     * @throws NullPointerException if either argument is null
     */
    public AgentToolException(ErrorCode errorCode, String message) {
        this(errorCode.name(), message);
    }

    /**
     * Describes a tool failure using a custom error code.
     *
     * @param errorCode the code identifying the failure category
     * @param message an explanation safe to show the caller
     * @throws NullPointerException if either argument is null
     */
    public AgentToolException(String errorCode, String message) {
        super(checkNotNull(message));
        this.errorCode = checkNotNull(errorCode);
    }

    /**
     * Identifies the failure category so callers can handle it without parsing
     * the explanatory message.
     *
     * @return the error code supplied at construction; never null
     */
    public String getErrorCode() {
        return errorCode;
    }
}
