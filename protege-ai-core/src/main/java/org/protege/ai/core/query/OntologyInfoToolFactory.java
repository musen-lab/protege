package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes ontology information for one ontology window. */
public final class OntologyInfoToolFactory implements AgentToolFactory<QueryArguments.OntologyQuery, OntologyInfoTool.Result> {
    /** Allows plugin discovery before an ontology is opened. */
    public OntologyInfoToolFactory() {
    }

    @Override
    public AgentToolDefinition<QueryArguments.OntologyQuery, OntologyInfoTool.Result> getDefinition() { return OntologyInfoTool.DEFINITION; }

    @Override
    public AgentTool<QueryArguments.OntologyQuery, OntologyInfoTool.Result> createTool(OWLEditorKit editorKit) {
        return new OntologyInfoTool(ActiveOntology.forWindow(editorKit));
    }
}
