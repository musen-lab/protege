package org.protege.ai.api;

import org.protege.editor.core.plugin.ProtegePluginInstance;

/**
 * A Protégé plugin operation that an agent can discover and invoke with a typed
 * input record.
 *
 * <p>A tool provides a name, a description, and an input type so callers can
 * discover its purpose and construct its arguments. Execution returns text
 * describing the outcome; the host manages the tool's lifecycle.
 *
 * @param <T> the tool's input record type
 */
public interface AgentTool<T extends Record> extends ProtegePluginInstance {

    /**
     * Identifies this tool for discovery and lookup by callers.
     *
     * @return the tool name; never null or blank
     */
    String getName();

    /**
     * Describes the operation and when an agent should use it.
     *
     * @return a description that helps callers choose the tool; never null or blank
     */
    String getDescription();

    /**
     * Describes the arguments this tool accepts, allowing callers to construct
     * a correctly typed input record.
     *
     * <p>Use a concrete, non-generic record, such as {@code SearchInput.class}. To
     * accept a list, use a wrapper record with a typed list field rather than
     * {@code List.class}. Fields may use types such as {@code List<SearchResult>}.
     *
     * <p>Input fields must be plain Java values, not OWL API objects. Convert IRI
     * strings and other references to OWL objects inside the {@code execute}
     * operation.
     *
     * @return the class of {@code T}, describing the record passed to execution
     */
    Class<T> getInputType();

    /**
     * Runs this tool's operation with the supplied arguments and describes its outcome.
     *
     * <p>Execution runs on the calling thread. Calls on the same tool may overlap.
     * Keep per-call data separate and protect shared mutable state. Callers must
     * keep slow work off the UI thread and coordinate execution with disposal.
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
     * Prepares this tool for use, for example by registering listeners.
     *
     * <p>The host calls this method after validating the tool's metadata.
     * Dependencies must already have been supplied by the factory.
     *
     * <p>Keep this method quick: the host calls it synchronously during registration.
     * Put expensive preparation or network requests in {@link #execute(Record)},
     * off the UI thread. The default implementation does nothing.
     *
     * @throws Exception if startup fails; the host rejects and disposes the tool
     */
    @Override
    default void initialise() throws Exception {}

    /**
     * Removes listeners and releases resources owned by this tool.
     *
     * <p>Do not close borrowed services shared with other tools or the host.
     * Cleanup must work even if {@link #initialise()} was never called or failed partway
     * through. Keep it quick; the host does not wait for running tool calls.
     * The default implementation does nothing.
     *
     * @throws Exception if cleanup fails
     */
    @Override
    default void dispose() throws Exception {}
}
