package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes axiom queries for one ontology window. */
public final class GetEntityAxiomsToolFactory implements AgentToolFactory<GetEntityAxiomsTool.Arguments, GetEntityAxiomsTool.Result> {

    /** Allows the plugin loader to construct this factory without an open ontology. */
    public GetEntityAxiomsToolFactory() {
    }

    @Override
    public AgentToolDefinition<GetEntityAxiomsTool.Arguments, GetEntityAxiomsTool.Result> getDefinition() {
        return GetEntityAxiomsTool.DEFINITION;
    }

    @Override
    public AgentTool<GetEntityAxiomsTool.Arguments, GetEntityAxiomsTool.Result> createTool(OWLEditorKit editorKit) {
        return new GetEntityAxiomsTool(ActiveOntology.forWindow(editorKit));
    }
}
