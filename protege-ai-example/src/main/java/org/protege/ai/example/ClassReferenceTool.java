package org.protege.ai.example;

import org.protege.ai.api.AgentTool;
import org.semanticweb.owlapi.model.OWLClass;

/** Demonstrates class conversion without looking up or changing an ontology. */
public final class ClassReferenceTool implements AgentTool<OWLClass, OWLClass> {

    @Override
    public String getName() {
        return "example_class_reference";
    }

    @Override
    public String getDescription() {
        return "Return a class reference unchanged. Does not check ontology membership.";
    }

    @Override
    public Class<OWLClass> getInputType() {
        return OWLClass.class;
    }

    @Override
    public Class<OWLClass> getOutputType() {
        return OWLClass.class;
    }

    @Override
    public OWLClass execute(OWLClass owlClass) {
        return owlClass;
    }
}
