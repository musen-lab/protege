package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes class restrictions for one ontology window. */
public final class ClassRestrictionsToolFactory implements AgentToolFactory<QueryArguments.ClassQuery, ClassRestrictionsTool.Result> {
    /** Allows plugin discovery before an ontology is opened. */
    public ClassRestrictionsToolFactory() {
    }

    @Override
    public AgentToolDefinition<QueryArguments.ClassQuery, ClassRestrictionsTool.Result> getDefinition() { return ClassRestrictionsTool.DEFINITION; }

    @Override
    public AgentTool<QueryArguments.ClassQuery, ClassRestrictionsTool.Result> createTool(OWLEditorKit editorKit) {
        return new ClassRestrictionsTool(ActiveOntology.forWindow(editorKit));
    }
}
