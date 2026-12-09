package org.protege.ai.api;

import java.util.List;
import java.util.Optional;

/** The tool discovery boundary used by agents and adapters. */
public interface ToolRegistry {

    /** Returns a read-only snapshot of registered tools; the registry owns their lifecycle. */
    List<? extends AgentTool<?, ?>> listTools();

    Optional<AgentTool<?, ?>> findTool(String name);
}
