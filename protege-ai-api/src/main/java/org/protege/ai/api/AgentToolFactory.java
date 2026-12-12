package org.protege.ai.api;

import org.protege.editor.owl.OWLEditorKit;

/**
 * Creates tool instances and supplies their dependencies.
 *
 * Register the factory class in plugin.xml. It must have a public
 * no-argument constructor. Keep factory construction quick and avoid
 * retaining resources that need cleanup: the host does not initialize
 * or dispose factories.
 */
public interface AgentToolFactory<I extends Record> {

    /**
     * Creates a new tool with all required dependencies supplied.
     *
     * Do not call initialise(). The host validates the returned tool's
     * metadata, then calls initialise() if registration succeeds.
     *
     * The host disposes returned tools, including tools rejected during
     * registration. If this method throws before returning a tool, it
     * must clean up any resources it acquired.
     *
     * Tools must not close shared services they do not own.
     *
     * @param editorKit the ontology window that will own the tool
     * @return a new tool; never null
     * @throws Exception if the tool cannot be created
     */
    AgentTool<I> createTool(OWLEditorKit editorKit) throws Exception;
}
