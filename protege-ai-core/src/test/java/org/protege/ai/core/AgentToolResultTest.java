package org.protege.ai.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.AgentToolResult;

import static org.junit.Assert.*;

public class AgentToolResultTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());

    @Test
    public void outcomesExposeStatusAndResponseText() {
        AgentToolResult success = AgentToolResult.success("Saved.");
        AgentToolResult failure = AgentToolResult.failed("READ_ONLY", "The file is read-only.");
        assertTrue(success instanceof AgentToolResult.Success);
        assertTrue(failure instanceof AgentToolResult.Failed);
        assertEquals("SUCCESS", success.status());
        assertEquals("Saved.", success.message());
        assertEquals("READ_ONLY", failure.status());
        assertEquals("The file is read-only.", failure.message());
    }

    @Test
    public void factoriesRetainTheSuppliedMessagesAndErrorCodes() {
        String response = "Created a reference; the ontology is unchanged.";
        var success = AgentToolResult.success(response);
        assertEquals(new AgentToolResult.Success(response), success);
        assertSame(response, success.message());
        String code = "CUSTOM_ERROR";
        String message = "Provide an absolute IRI.";
        var failure = AgentToolResult.failed(code, message);
        assertEquals(new AgentToolResult.Failed(code, message), failure);
        assertSame(code, failure.status());
        assertSame(message, failure.message());
    }

    @Test
    public void asTextIncludesComputedSuccessStatusAndSuppliedFailureCode() {
        assertEquals("status: SUCCESS\nmessage:\nSaved.", AgentToolResult.success("Saved.").asText());
        assertEquals("status: READ_ONLY\nmessage:\nThe file is read-only.",
                AgentToolResult.failed("READ_ONLY", "The file is read-only.").asText());
    }

    @Test
    public void asTextPreservesVerbatimMultilineUnicodeAndFormatCharactersWithoutMutation() {
        String message = "First line\n\"quoted\" \\ path %s 100% 😀";
        var success = AgentToolResult.success(message);
        var failure = AgentToolResult.failed("CUSTOM_%s", message);
        assertEquals("status: SUCCESS\nmessage:\n" + message, success.asText());
        assertEquals("status: CUSTOM_%s\nmessage:\n" + message, failure.asText());
        assertSame(message, success.message()); assertSame(message, failure.message());
        assertEquals("SUCCESS", success.status()); assertEquals("CUSTOM_%s", failure.status());
    }

    @Test
    public void codecSerializesTheCurrentOutcomeRecordsWithoutSynthesizingAPayload() throws Exception {
        var success = AgentToolResult.success("Saved.");
        var failure = AgentToolResult.failed("READ_ONLY", "The file is read-only.");
        // Success.status() is computed, not a record component or Jackson bean getter.
        assertEquals(jsonMapper.readTree("{\"message\":\"Saved.\"}"),
                jsonMapper.readTree(jsonCodec.serialize(success)));
        assertEquals(jsonMapper.readTree("{\"status\":\"READ_ONLY\",\"message\":\"The file is read-only.\"}"),
                jsonMapper.readTree(jsonCodec.serialize(failure)));
        assertEquals("SUCCESS", success.status());
        assertEquals("READ_ONLY", failure.status());
    }
}
