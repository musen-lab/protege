package org.protege.ai.api;

import org.protege.editor.core.plugin.ProtegePluginInstance;

/**
 * An operation that accepts a typed input record and returns response text.
 *
 * @param <T> the tool's input record type
 */
public interface AgentTool<T extends Record> extends ProtegePluginInstance {

    /** Returns the name callers use to find this tool. It must not be null or blank. */
    String getName();

    /** Explains what the tool does and when to use it. Must not be null or blank. */
    String getDescription();

    /**
     * Returns the class of the input record accepted by this tool; never null.
     *
     * <p>Use a concrete, non-generic record, such as {@code SearchInput.class}. To
     * accept a list, use a wrapper record with a typed list field rather than
     * {@code List.class}. Fields may use types such as {@code List<SearchResult>}.
     *
     * <p>Input fields must be plain Java values, not OWL API objects. Convert IRI
     * strings and other references to OWL objects inside the operation.
     *
     * @return the class of {@code T}, describing the record passed to execution
     */
    Class<T> getInputType();

    /**
     * Performs the operation on the calling thread and returns its response text.
     *
     * Calls on the same tool may overlap. Keep per-call data separate and protect
     * shared mutable state. Callers must keep slow work off the UI thread and
     * coordinate execution with disposal.
     *
     * <p>The response should describe the actual outcome. If the operation proposes
     * or applies ontology changes, make that distinction clear. Keep response text
     * and exception messages safe to show the caller.
     *
     * @param arguments the input record of type {@code T}, described by {@link #getInputType()}
     * @return the tool's response text
     * @throws AgentToolException if the tool reports an execution failure; its code
     * and message describe the problem
     */
    String execute(T arguments) throws AgentToolException;

    /**
     * Starts lifecycle work, such as registering listeners, after metadata validation.
     * Dependencies must already have been supplied by the factory.
     *
     * Keep this method quick: the host calls it synchronously during registration.
     * Put expensive preparation or network requests in execute(), off the UI thread.
     * The default implementation does nothing.
     *
     * @throws Exception if startup fails; the host rejects and disposes the tool
     */
    @Override
    default void initialise() throws Exception {}

    /**
     * Removes listeners and releases resources owned by this tool.
     * Do not close borrowed services shared with other tools or the host.
     *
     * Cleanup must work even if initialise() was never called or failed partway
     * through. Keep it quick; the host does not wait for running tool calls.
     * The default implementation does nothing.
     *
     * @throws Exception if cleanup fails
     */
    @Override
    default void dispose() throws Exception {}
}
