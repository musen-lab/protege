package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes equivalent classes for one ontology window. */
public final class EquivalentClassesToolFactory implements AgentToolFactory<QueryArguments.ClassQuery, EquivalentClassesTool.Result> {
    /** Allows plugin discovery before an ontology is opened. */
    public EquivalentClassesToolFactory() {
    }

    @Override
    public AgentToolDefinition<QueryArguments.ClassQuery, EquivalentClassesTool.Result> getDefinition() { return EquivalentClassesTool.DEFINITION; }

    @Override
    public AgentTool<QueryArguments.ClassQuery, EquivalentClassesTool.Result> createTool(OWLEditorKit editorKit) {
        return new EquivalentClassesTool(ActiveOntology.forWindow(editorKit));
    }
}
