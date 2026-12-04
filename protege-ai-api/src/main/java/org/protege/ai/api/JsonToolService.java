package org.protege.ai.api;

import java.util.Optional;

/** Schemas and JSON invocation for the tools in one registry. */
public interface JsonToolService {

    /** Returns cached input and output JSON Schemas (draft 2020-12), or empty if the tool is unavailable. */
    Optional<AgentToolSchemas> findSchemas(String name);

    /**
     * Returns a JSON array with each registered tool's name, description, and inputSchema (a JSON object).
     * Takes a snapshot in registration order without invoking tools. Empty or closed registries return [].
     */
    String exportDefinitions();

    /**
     * Applies defaults, validates input, runs the tool, and validates its serialized result.
     * Success retains both the original Java result and JSON. Failures use the shared ToolFailure type.
     * Runs on the caller's thread; keep expensive calls off Swing's thread.
     */
    AgentToolResult execute(String name, String inputJson);
}
