package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes annotation queries for one ontology window. */
public final class GetAnnotationsToolFactory implements AgentToolFactory<GetAnnotationsTool.Arguments, GetAnnotationsTool.Result> {

    /** Allows the plugin loader to construct this factory without an open ontology. */
    public GetAnnotationsToolFactory() {
    }

    @Override
    public AgentToolDefinition<GetAnnotationsTool.Arguments, GetAnnotationsTool.Result> getDefinition() {
        return GetAnnotationsTool.DEFINITION;
    }

    @Override
    public AgentTool<GetAnnotationsTool.Arguments, GetAnnotationsTool.Result> createTool(OWLEditorKit editorKit) {
        return new GetAnnotationsTool(ActiveOntology.forWindow(editorKit));
    }
}
