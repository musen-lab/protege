package org.protege.ai.example;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ToolStatus;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.parameters.Imports;

import java.util.Objects;
import java.util.function.Supplier;

/** A small read-only example, counting asserted content in the active ontology only. */
public final class OntologyCountsTool implements AgentTool<OntologyCountsArguments> {

    private final Supplier<OWLOntology> activeOntology;

    public OntologyCountsTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = Objects.requireNonNull(activeOntology);
    }

    @Override
    public String getName() {
        return "example_ontology_counts";
    }

    @Override
    public String getDescription() {
        return "Count asserted classes and axioms in the active ontology, excluding imports.";
    }

    @Override
    public Class<OntologyCountsArguments> getInputType() {
        return OntologyCountsArguments.class;
    }

    @Override
    public AgentToolResult execute(OntologyCountsArguments arguments) {
        if (arguments == null) {
            return new AgentToolResult.Failed(ToolStatus.INVALID_INPUT, "Provide the ontology-count arguments record.");
        }
        // Resolve once per call, so changing the active ontology does not leave a stale reference.
        OWLOntology ontology = activeOntology.get();
        if (ontology == null) {
            return new AgentToolResult.Failed("Open an ontology before requesting counts.");
        }
        return new AgentToolResult.Success("Counted classes and axioms in the active ontology, excluding imports.",
                new OntologyCountsResult(ontology.getClassesInSignature(Imports.EXCLUDED).size(),
                        ontology.getAxiomCount(Imports.EXCLUDED)));
    }
}
