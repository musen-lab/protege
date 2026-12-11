package org.protege.ai.core;

import org.protege.ai.api.*;

public class AgentToolExecutor {

    private final AgentToolInputProcessor inputProcessor;

    public AgentToolExecutor(AgentToolInputProcessor inputProcessor) {
        this.inputProcessor = inputProcessor;
    }

    public <T extends Record> AgentToolResult execute(AgentTool<T> agentTool,
                                                      String inputString,
                                                      AgentToolInputContract<T> inputContract) {
        try {
            var input = inputProcessor.process(inputString, inputContract);
            var output = agentTool.execute(input);
            return AgentToolResult.success(output);
        } catch (AgentToolException e) {
            return AgentToolResult.failed(e.getErrorCode(), e.getMessage());
        }
    }
}
