package org.protege.ai.core;

import org.junit.Test;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ToolFailure;

import java.util.List;

import static org.junit.Assert.*;
import static org.protege.ai.api.ToolStatus.*;

public class AgentToolTypedContractTest {

    @Test
    public void responsesRequireCompleteSuccessOrNonSuccessFailure() {
        assertThrows(NullPointerException.class, () -> new AgentToolResult.Success<>(null, "{}"));
        assertThrows(NullPointerException.class, () -> new AgentToolResult.Success<>("value", null));
        assertThrows(NullPointerException.class, () -> new ToolFailure(null, "Failure"));
        assertThrows(NullPointerException.class, () -> new ToolFailure(EXECUTION_ERROR, null));
        assertThrows(IllegalArgumentException.class, () -> new ToolFailure(SUCCESS, "{}"));
        for (var status : List.of(NO_SUCH_TOOL, INVALID_INPUT, EXECUTION_ERROR, REGISTRY_CLOSED)) {
            var failure = new ToolFailure(status, "Failure");
            assertFalse(failure.isSuccess());
            assertEquals(status, failure.status());
            assertEquals("Failure", failure.content());
        }
    }

    @Test
    public void definitionRequiresNameDescriptionAndBothTypes() {
        assertThrows(IllegalArgumentException.class,
                () -> new AgentToolDefinition<>(" ", "Find", String.class, String.class));
        assertThrows(IllegalArgumentException.class,
                () -> new AgentToolDefinition<>("find", " ", String.class, String.class));
        assertThrows(NullPointerException.class,
                () -> new AgentToolDefinition<>("find", "Find", null, String.class));
        assertThrows(NullPointerException.class,
                () -> new AgentToolDefinition<>("find", "Find", String.class, null));
    }
}
