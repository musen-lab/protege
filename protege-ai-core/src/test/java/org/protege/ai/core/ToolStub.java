package org.protege.ai.core;

import org.protege.ai.api.AgentTool;

/** A tool with explicit metadata and a test-supplied operation. */
record ToolStub<I, O>(String name, String description, Class<I> inputType, Class<O> outputType,
                      Invocation<I, O> invocation) implements AgentTool<I, O> {
    @FunctionalInterface
    interface Invocation<I, O> {
        O execute(I input) throws Exception;
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public Class<I> getInputType() { return inputType; }
    public Class<O> getOutputType() { return outputType; }

    @Override
    public O execute(I input) throws Exception {
        return invocation.execute(input);
    }
}
