package org.protege.ai.core;

import org.protege.ai.api.ToolFailure.Detail;

import java.util.List;

/** JSON input could not be converted to the codec's declared Java input type. */
public final class InvalidToolArgumentsException extends Exception {
    private final List<Detail> details;

    InvalidToolArgumentsException(String message) {
        this(message, List.of());
    }

    InvalidToolArgumentsException(String message, List<Detail> details) {
        super(message);
        this.details = List.copyOf(details);
    }

    /** Returns immutable field-validation details, when available. */
    public List<Detail> details() {
        return details;
    }
}
