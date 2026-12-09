package org.protege.ai.example;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;
import org.semanticweb.owlapi.model.OWLClass;

/** Creates the context-free class-reference example. */
public final class ClassReferenceToolFactory implements AgentToolFactory<OWLClass, OWLClass> {
    @Override
    public AgentTool<OWLClass, OWLClass> createTool(OWLEditorKit editorKit) {
        return new ClassReferenceTool();
    }
}
