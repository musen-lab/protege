package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes parent and child queries for one ontology window. */
public final class ClassHierarchyToolFactory implements AgentToolFactory<ClassHierarchyTool.Arguments, ClassHierarchyTool.Result> {

    /** Allows the plugin loader to construct this factory without an open ontology. */
    public ClassHierarchyToolFactory() {
    }

    @Override
    public AgentToolDefinition<ClassHierarchyTool.Arguments, ClassHierarchyTool.Result> getDefinition() {
        return ClassHierarchyTool.DEFINITION;
    }

    @Override
    public AgentTool<ClassHierarchyTool.Arguments, ClassHierarchyTool.Result> createTool(OWLEditorKit editorKit) {
        return new ClassHierarchyTool(ActiveOntology.forWindow(editorKit));
    }
}
