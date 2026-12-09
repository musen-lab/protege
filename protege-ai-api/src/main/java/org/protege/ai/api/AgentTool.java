package org.protege.ai.api;

import org.protege.editor.core.plugin.ProtegePluginInstance;

/**
 * An operation that an agent can call using typed Java input and output.
 */
public interface AgentTool<I, O> extends ProtegePluginInstance {

    /** Returns the name callers use to find this tool. It must not be null or blank. */
    String getName();

    /** Explains what the tool does and when to use it. Must not be null or blank. */
    String getDescription();

    /**
     * Returns the class of the object passed to execute(); never null.
     *
     * Use a non-generic reference type, such as SearchInput.class. To accept a
     * list, use a wrapper record with a typed list field rather than List.class.
     * Fields inside the wrapper may use types such as {@code List<SearchResult>}.
     */
    Class<I> getInputType();

    /**
     * Returns the class of the object returned by execute(); never null.
     * The same type rules apply as for getInputType().
     */
    Class<O> getOutputType();

    /**
     * Performs the operation on the calling thread.
     *
     * Calls on the same tool may overlap. Keep per-call data separate and protect
     * shared mutable state. Callers must keep slow work off the UI thread and
     * coordinate execution with disposal.
     *
     * @param arguments the input object described by getInputType()
     * @return a non-null result of the type described by getOutputType(). Prefer records with
     * immutable contents and unmodifiable collections.
     * @throws AgentToolException for an expected failure, with a message safe to show the caller
     * @throws Exception if the operation fails; callers are responsible for handling exceptions
     */
    O execute(I arguments) throws Exception;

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
    default void initialise() throws Exception {
    }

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
    default void dispose() throws Exception {
    }
}
