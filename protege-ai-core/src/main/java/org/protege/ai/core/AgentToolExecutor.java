package org.protege.ai.core;

import org.protege.ai.api.*;

import javax.annotation.Nonnull;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * An execution adapter that prepares JSON arguments, invokes an agent tool, and
 * represents its outcome as an {@link AgentToolResult}.
 *
 * <p>Input processing and tool execution failures reported as {@link AgentToolException}
 * become failed results. Other exceptions propagate to the caller.
 */
public class AgentToolExecutor {

    private final AgentToolInputProcessor inputProcessor;

    /**
     * Creates an executor that uses the supplied processor to validate and bind tool arguments.
     *
     * @param inputProcessor the processor used to prepare each call's input record
     */
    public AgentToolExecutor(@Nonnull AgentToolInputProcessor inputProcessor) {
        this.inputProcessor = checkNotNull(inputProcessor, "AgentToolInputProcessor cannot be null");
    }

    /**
     * Validates and binds JSON arguments using the supplied contract, then invokes
     * the tool with the resulting input record.
     *
     * <p>The call runs synchronously on the calling thread. Invalid arguments and
     * failures reported by the tool become failed results carrying the exception's
     * error code and message; a successful call returns the tool's response message.
     *
     * @param <T> the input record type shared by the tool and its contract
     * @param agentTool the tool to invoke
     * @param inputString the tool arguments as JSON
     * @param inputContract the validation and binding contract for this tool's input
     * @return the successful response or a failure describing the argument or execution error
     */
    public <T extends Record> AgentToolResult execute(@Nonnull AgentTool<T> agentTool,
                                                      @Nonnull String inputString,
                                                      @Nonnull AgentToolInputContract<T> inputContract) {
        try {
            var input = inputProcessor.process(inputString, inputContract);
            var output = agentTool.execute(input);
            return AgentToolResult.success(output);
        } catch (AgentToolException e) {
            return AgentToolResult.failed(e.getErrorCode(), e.getMessage());
        }
    }
}
