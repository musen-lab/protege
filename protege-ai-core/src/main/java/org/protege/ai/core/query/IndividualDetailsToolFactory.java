package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes individual details for one ontology window. */
public final class IndividualDetailsToolFactory implements AgentToolFactory<QueryArguments.IndividualQuery, IndividualDetailsTool.Result> {
    /** Allows plugin discovery before an ontology is opened. */
    public IndividualDetailsToolFactory() {
    }

    @Override
    public AgentToolDefinition<QueryArguments.IndividualQuery, IndividualDetailsTool.Result> getDefinition() { return IndividualDetailsTool.DEFINITION; }

    @Override
    public AgentTool<QueryArguments.IndividualQuery, IndividualDetailsTool.Result> createTool(OWLEditorKit editorKit) {
        return new IndividualDetailsTool(ActiveOntology.forWindow(editorKit));
    }
}
