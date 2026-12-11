package org.protege.ai.core;

import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.ErrorCode;

public class InvalidToolArgumentsException extends AgentToolException {

    InvalidToolArgumentsException(String message) {
        super(ErrorCode.INVALID_ARGUMENTS, message);
    }
}
