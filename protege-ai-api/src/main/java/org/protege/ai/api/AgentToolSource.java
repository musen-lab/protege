package org.protege.ai.api;

/** Supplies a fresh, setup but uninitialized instance, without requiring a plugin runtime. */
public interface AgentToolSource<I, O> {

    String getId();

    AgentTool<I, O> newInstance() throws Exception;
}
