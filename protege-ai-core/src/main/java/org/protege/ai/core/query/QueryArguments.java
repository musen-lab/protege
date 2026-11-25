package org.protege.ai.core.query;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.OptBoolean;
import org.semanticweb.owlapi.model.OWLClass;

/** Inputs shared by tools that query the same kind of ontology object. */
public final class QueryArguments {
    private QueryArguments() {
    }

    /**
     * Selects ontology metadata and counts.
     * @param includeImports whether to include loaded imports
     * @param limit maximum rows per list, from 1 to 1000
     */
    public record OntologyQuery(
            @JsonPropertyDescription("Include already loaded imports; no network loading.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum rows per variable-length list, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
    }

    /**
     * Looks up all entity types at an exact IRI.
     * @param entityIri full entity IRI; labels and prefixes are not expanded
     * @param includeImports whether to include loaded imports
     * @param limit maximum rows per list, from 1 to 1000
     */
    public record EntityQuery(
            @JsonPropertyDescription("Full absolute entity IRI; labels and prefixes are not expanded.") String entityIri,
            @JsonPropertyDescription("Include already loaded imports; no network loading.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum rows per variable-length list, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
    }

    /**
     * Selects a named class and its recorded statements.
     * @param classIri class reference supplied as a full IRI
     * @param includeImports whether to include loaded imports
     * @param limit maximum result rows, from 1 to 1000
     */
    public record ClassQuery(
            @JsonPropertyDescription("Full absolute class IRI; labels and prefixes are not expanded.") OWLClass classIri,
            @JsonPropertyDescription("Include already loaded imports; no network loading.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum rows per variable-length list, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
    }

    /**
     * Selects object, data, or annotation properties at an exact IRI.
     * @param propertyIri full property IRI
     * @param includeImports whether to include loaded imports
     * @param limit maximum result rows, from 1 to 1000
     */
    public record PropertyQuery(
            @JsonPropertyDescription("Full absolute object, data, or annotation property IRI.") String propertyIri,
            @JsonPropertyDescription("Include already loaded imports; no network loading.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum rows per variable-length list, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
    }

    /**
     * Selects a named individual's recorded types and outgoing property assertions.
     * @param individualIri full individual IRI
     * @param includeImports whether to include loaded imports
     * @param limit maximum result rows, from 1 to 1000
     */
    public record IndividualQuery(
            @JsonPropertyDescription("Full absolute named-individual IRI; labels and prefixes are not expanded.") String individualIri,
            @JsonPropertyDescription("Include already loaded imports; no network loading.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum rows per variable-length list, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
    }
}
