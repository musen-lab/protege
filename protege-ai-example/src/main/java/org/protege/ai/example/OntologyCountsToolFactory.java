package org.protege.ai.example;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Supplies a live ontology lookup rather than capturing the current ontology. */
public final class OntologyCountsToolFactory implements AgentToolFactory<OntologyCountsArguments, OntologyCountsResult> {
    @Override
    public AgentTool<OntologyCountsArguments, OntologyCountsResult> createTool(OWLEditorKit editorKit) {
        return new OntologyCountsTool(editorKit.getOWLModelManager()::getActiveOntology);
    }
}
