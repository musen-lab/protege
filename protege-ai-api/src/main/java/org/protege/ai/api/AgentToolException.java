package org.protege.ai.api;

import static com.google.common.base.Preconditions.checkNotNull;

public class AgentToolException extends Exception {

    private final String errorCode;

    public AgentToolException(ErrorCode errorCode, String message) {
        this(errorCode.name(), message);
    }

    public AgentToolException(String errorCode, String message) {
        super(checkNotNull(message));
        this.errorCode = checkNotNull(errorCode);
    }

    public String getErrorCode() {
        return errorCode;
    }
}
