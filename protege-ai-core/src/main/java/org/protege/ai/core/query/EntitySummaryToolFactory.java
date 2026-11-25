package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes entity summaries for one ontology window. */
public final class EntitySummaryToolFactory implements AgentToolFactory<QueryArguments.EntityQuery, EntitySummaryTool.Result> {
    /** Allows plugin discovery before an ontology is opened. */
    public EntitySummaryToolFactory() {
    }

    @Override
    public AgentToolDefinition<QueryArguments.EntityQuery, EntitySummaryTool.Result> getDefinition() { return EntitySummaryTool.DEFINITION; }

    @Override
    public AgentTool<QueryArguments.EntityQuery, EntitySummaryTool.Result> createTool(OWLEditorKit editorKit) {
        return new EntitySummaryTool(ActiveOntology.forWindow(editorKit));
    }
}
