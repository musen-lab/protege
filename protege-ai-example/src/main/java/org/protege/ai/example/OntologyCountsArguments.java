package org.protege.ai.example;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

public record OntologyCountsArguments(String ontologyIri) {

    @JsonProperty("ontologyIri")
    @JsonPropertyDescription(
        "The declared IRI of the ontology whose counts should be retrieved. " +
        "The ontology must already be loaded in the current Protégé editor.")
    public String getOntologyIri() {
        return ontologyIri;
    }
}
