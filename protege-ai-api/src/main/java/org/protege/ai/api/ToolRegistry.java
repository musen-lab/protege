package org.protege.ai.api;

import java.util.List;
import java.util.Optional;

/** The tool discovery boundary used by agents and adapters. */
public interface ToolRegistry {

    List<AgentToolDefinition<?, ?>> listTools();

    Optional<AgentToolDefinition<?, ?>> findTool(String name);
}
