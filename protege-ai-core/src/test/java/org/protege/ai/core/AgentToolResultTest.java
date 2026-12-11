package org.protege.ai.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.AgentToolResult;

import static org.junit.Assert.*;

public class AgentToolResultTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    public record SavedFile(String name, long bytes) {}

    @Test
    public void outcomesRetainTypedPayloadsWithoutAddingStatusOrMessage() {
        var data = new SavedFile("report.txt", 100);
        AgentToolResult<SavedFile> success = AgentToolResult.success(data);
        AgentToolResult<SavedFile> failure = AgentToolResult.failed(data);
        assertTrue(success instanceof AgentToolResult.Success<?>);
        assertTrue(failure instanceof AgentToolResult.Failed<?>);
        assertSame(data, success.payload());
        assertSame(data, failure.payload());
        assertEquals(data.name(), success.payload().name());
        assertEquals("text", AgentToolResult.success("text").payload());
        assertNull(AgentToolResult.success(null).payload());
        assertNull(AgentToolResult.failed(null).payload());
    }

    @Test
    public void helperPayloadsCarryMessagesAndErrorCodes() {
        var success = AgentToolResults.success("Saved.");
        assertTrue(success instanceof AgentToolResult.Success<?>);
        assertEquals("Saved.", success.payload().message());
        var failure = AgentToolResults.failed("READ_ONLY", "The file is read-only.");
        assertTrue(failure instanceof AgentToolResult.Failed<?>);
        assertEquals(new AgentToolResults.ErrorPayload("READ_ONLY", "The file is read-only."), failure.payload());
        var invalid = AgentToolResults.invalidInput("Provide a name.");
        assertTrue(invalid instanceof AgentToolResult.Failed<?>);
        assertEquals("INVALID_INPUT", invalid.payload().errorCode());
        assertEquals("Provide a name.", invalid.payload().errorMessage());
    }

    @Test
    public void codecUsesGenericPayloadForBothOutcomes() throws Exception {
        var codec = jsonCodec;
        var json = new ObjectMapper();
        var data = new SavedFile("report.txt", 100);
        var result = AgentToolResult.success(data);
        var success = json.readTree(codec.serialize(result));
        assertEquals(1, success.size());
        assertEquals("report.txt", success.at("/payload/name").asText());
        assertEquals(100, success.at("/payload/bytes").asLong());
        assertSame(data, result.payload());
        var failure = json.readTree(codec.serialize(AgentToolResults.invalidInput("Provide a name.")));
        assertEquals(1, failure.size());
        assertEquals("INVALID_INPUT", failure.at("/payload/errorCode").asText());
        assertEquals("Provide a name.", failure.at("/payload/errorMessage").asText());
        assertEquals("{\"payload\":null}", codec.serialize(AgentToolResult.failed(null)));
    }
}
