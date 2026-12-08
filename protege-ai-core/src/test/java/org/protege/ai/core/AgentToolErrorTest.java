package org.protege.ai.core;

import org.junit.Test;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.ToolFailure;
import org.protege.ai.api.ToolFailure.Detail;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.protege.ai.api.ToolStatus.*;

public class AgentToolErrorTest {

    @Test
    public void errorDetailsAreImmutableAndLegacyFailureConstructorStillWorks() {
        var details = new ArrayList<>(List.of(new Detail("/scope", "Choose DIRECT or ALL.")));
        var exception = new AgentToolException("BAD_SCOPE", "Unsupported scope.", details);
        var failure = new ToolFailure(TOOL_ERROR, exception.getMessage(), exception.code(), details);
        details.clear();
        assertEquals(1, exception.details().size());
        assertEquals(1, failure.details().size());
        assertThrows(UnsupportedOperationException.class, () -> failure.details().clear());
        assertThrows(UnsupportedOperationException.class, () -> exception.details().clear());
        assertEquals("NO_SUCH_TOOL", new ToolFailure(NO_SUCH_TOOL, "Missing tool.").code());
        assertThrows(IllegalArgumentException.class, () -> new AgentToolException(" ", "Message"));
        assertThrows(IllegalArgumentException.class, () -> new AgentToolException("CODE", " "));
        assertThrows(IllegalArgumentException.class, () -> new ToolFailure(TOOL_ERROR, "Message", "", List.of()));
    }
}
