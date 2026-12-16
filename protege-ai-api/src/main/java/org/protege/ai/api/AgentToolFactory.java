package org.protege.ai.api;

import org.protege.editor.owl.OWLEditorKit;

/**
 * A plugin factory that creates agent tools for an ontology editor window.
 *
 * <p>The factory supplies each tool's dependencies; the host manages the returned
 * tool's initialization and disposal.
 *
 * <p>Register the factory class in {@code plugin.xml}. It must have a public
 * no-argument constructor. Keep factory construction quick and avoid
 * retaining resources that need cleanup: the host does not initialize
 * or dispose factories.
 *
 * @param <I> the input record type accepted by the tools this factory creates
 */
public interface AgentToolFactory<I extends Record> {

    /**
     * Creates a tool for the given Protégé window, supplying the dependencies it
     * needs to perform its operation.
     *
     * <p>Do not call {@link AgentTool#initialise()}. The host validates the returned
     * tool's metadata, then initializes it if registration succeeds.
     *
     * <p>The host disposes returned tools, including tools rejected during
     * registration. If this method throws before returning a tool, it
     * must clean up any resources it acquired.
     *
     * <p>Tools must not close shared services they do not own.
     *
     * @param editorKit the ontology window that will own the tool
     * @return a new tool; never null
     * @throws Exception if the tool cannot be created
     */
    AgentTool<I> createTool(OWLEditorKit editorKit) throws Exception;
}
