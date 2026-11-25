package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes property details for one ontology window. */
public final class PropertyDetailsToolFactory implements AgentToolFactory<QueryArguments.PropertyQuery, PropertyDetailsTool.Result> {
    /** Allows plugin discovery before an ontology is opened. */
    public PropertyDetailsToolFactory() {
    }

    @Override
    public AgentToolDefinition<QueryArguments.PropertyQuery, PropertyDetailsTool.Result> getDefinition() { return PropertyDetailsTool.DEFINITION; }

    @Override
    public AgentTool<QueryArguments.PropertyQuery, PropertyDetailsTool.Result> createTool(OWLEditorKit editorKit) {
        return new PropertyDetailsTool(ActiveOntology.forWindow(editorKit));
    }
}
