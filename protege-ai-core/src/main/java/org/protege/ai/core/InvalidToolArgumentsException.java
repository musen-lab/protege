package org.protege.ai.core;

/** Model JSON could not be validated or converted to the declared input record. */
public final class InvalidToolArgumentsException extends Exception {
    InvalidToolArgumentsException(String message) {
        super(message);
    }
}
