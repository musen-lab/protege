package org.protege.ai.example;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.ErrorCode;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import org.semanticweb.owlapi.model.parameters.Imports;

import static com.google.common.base.Preconditions.checkNotNull;

/** Counts asserted content in the requested loaded ontology and its imports without changing them. */
public final class OntologyCountsTool implements AgentTool<OntologyCountsArguments> {

    private final OWLOntologyManager manager;

    public OntologyCountsTool(OWLOntologyManager manager) {
        this.manager = checkNotNull(manager);
    }

    @Override
    public String getName() {
        return "getOntologyCounts";
    }

    @Override
    public String getDescription() {
        return "Count asserted classes and axioms in the given ontology including imports.";
    }

    @Override
    public Class<OntologyCountsArguments> getInputType() {
        return OntologyCountsArguments.class;
    }

    @Override
    public String execute(OntologyCountsArguments arguments) throws AgentToolException {
        if (arguments == null) {
            throw new AgentToolException(ErrorCode.INVALID_ARGUMENTS, "Provide the ontology-count arguments.");
        }
        IRI ontologyIri;
        try {
            ontologyIri = IRI.create(arguments.ontologyIri());
        } catch (Exception e) {
            throw new AgentToolException(ErrorCode.INVALID_ARGUMENTS, "Invalid ontology IRI: " + arguments.ontologyIri());
        }
        OWLOntology ontology = manager.getOntology(ontologyIri);
        if (ontology == null) {
            throw new AgentToolException(ErrorCode.NOT_FOUND, "The ontology could not be found.");
        }
        return JsonNodeFactory.instance.objectNode()
                .put("classCount", ontology.getClassesInSignature(Imports.INCLUDED).size())
                .put("axiomCount", ontology.getAxiomCount(Imports.INCLUDED))
                .toString();
    }
}
