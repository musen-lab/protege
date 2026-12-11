package org.protege.ai.api;

/** Tool outcome categories reported through AgentToolResult. */
@Deprecated
public enum ToolStatus {
    SUCCESS, NO_SUCH_TOOL, INVALID_INPUT, TOOL_ERROR, EXECUTION_ERROR, INTERRUPTED, REGISTRY_CLOSED
}
