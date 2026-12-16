package org.protege.ai.api;

import java.util.List;
import java.util.Optional;

/**
 * A directory of registered agent tools, exposing their names and instances
 * for discovery and invocation.
 *
 * <p>The registry owns the tools' lifecycle; callers use it to find tools rather
 * than initialize or dispose them.
 */
public interface ToolRegistry {

    /**
     * Lists the names available for tool lookup.
     *
     * @return a read-only snapshot of registered tool names
     */
    List<String> listTools();

    /**
     * Looks up a registered tool by name so callers can inspect or invoke it.
     *
     * @param name the name of the tool to find
     * @return the matching tool, or an empty optional if no tool has that name
     */
    Optional<AgentTool<?>> findTool(String name);
}
