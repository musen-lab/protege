package org.protege.ai.example;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Supplies the window's data factory to the tool, not to JSON conversion. */
public final class ClassReferenceToolFactory implements AgentToolFactory<ClassReferenceArguments> {
    @Override
    public AgentTool<ClassReferenceArguments> createTool(OWLEditorKit editorKit) {
        return new ClassReferenceTool(editorKit.getOWLModelManager().getOWLDataFactory());
    }
}
