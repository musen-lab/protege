package org.protege.ai.core.query;

import org.protege.ai.api.ToolNullable;

import java.util.List;

/** Immutable values shared by the read-only ontology tools. */
public final class QueryResults {

    private QueryResults() {
    }

    /** OWL entity types, including types that can share an IRI through punning. */
    public enum EntityKind {
        /** A named class. */ CLASS,
        /** A property relating individuals. */ OBJECT_PROPERTY,
        /** A property with literal values. */ DATA_PROPERTY,
        /** A property used for annotations. */ ANNOTATION_PROPERTY,
        /** A named individual. */ NAMED_INDIVIDUAL,
        /** A literal datatype. */ DATATYPE
    }

    /**
     * Identifies a source even when its ontology or version IRI is absent.
     * @param ontologyIri ontology IRI, or null for an anonymous ontology
     * @param versionIri version IRI, or null when absent
     * @param documentIri document location or manager-assigned identifier
     */
    public record OntologySource(@ToolNullable String ontologyIri, @ToolNullable String versionIri,
                                 String documentIri) {
    }

    /**
     * States which ontology was selected and whether imported statements were included.
     * @param activeOntology ontology selected when the call began
     * @param includeImports whether the loaded imports closure was queried
     * @param semantics {@code ASSERTED} for recorded statements
     */
    public record Scope(OntologySource activeOntology, boolean includeImports, String semantics) {
    }

    /**
     * A literal's text and type, without converting its lexical value.
     * @param value original lexical value
     * @param datatypeIri full datatype IRI
     * @param language language tag, or an empty string for an untagged literal
     */
    public record LiteralValue(String value, String datatypeIri, String language) {
    }

    /**
     * Identifies one entity type at an IRI and retains all its recorded literal labels.
     * @param iri full entity IRI
     * @param type entity type at that IRI
     * @param labels distinct labels from the queried scope
     */
    public record Entity(String iri, EntityKind type, List<LiteralValue> labels) {
        /** Copies labels so later calls cannot change a returned entity. */
        public Entity {
            labels = List.copyOf(labels);
        }
    }

    /** Distinguishes literal values from IRI references and anonymous-node references. */
    public enum ValueKind {
        /** Text with a datatype and optional language. */ LITERAL,
        /** A full IRI reference. */ IRI,
        /** An anonymous-node reference local to its source. */ ANONYMOUS
    }

    /**
     * Datatype and language apply only to literals.
     * @param kind how to interpret the value
     * @param value literal text, full IRI, or anonymous-node identifier
     * @param datatypeIri literal datatype IRI, or null for a nonliteral value
     * @param language literal language tag (possibly empty), or null for a nonliteral value
     */
    public record AnnotationValue(ValueKind kind, String value, @ToolNullable String datatypeIri,
                                  @ToolNullable String language) {
    }

    /**
     * One annotation assertion and the ontology containing it.
     * @param propertyIri full annotation-property IRI
     * @param value annotation value, retaining its kind
     * @param source ontology containing the assertion
     */
    public record Annotation(String propertyIri, AnnotationValue value, OntologySource source) {
    }

    /**
     * One recorded axiom in OWL Functional Syntax, with full IRIs and source identity.
     * @param type OWL axiom type name
     * @param functionalSyntax complete axiom text, including axiom annotations
     * @param source ontology containing the axiom
     */
    public record Axiom(String type, String functionalSyntax, OntologySource source) {
    }

    /**
     * A named term or an anonymous expression, with its complete OWL syntax.
     * @param type expression kind
     * @param iri full identifier for a named value, otherwise null
     * @param functionalSyntax expression written with full IRIs
     */
    public record Expression(String type, @ToolNullable String iri, String functionalSyntax) {
    }

    /**
     * A recorded relationship with its original axiom and source.
     * @param relation relationship or characteristic name
     * @param propertyIri property involved, or null for a class relationship
     * @param inverseProperty whether the property expression is an inverse
     * @param expression related class, data range, or property, when applicable
     * @param value individual or literal value, when applicable
     * @param axiom complete source axiom
     */
    public record Fact(String relation, @ToolNullable String propertyIri, boolean inverseProperty,
                       @ToolNullable Expression expression, @ToolNullable AnnotationValue value, Axiom axiom) {
    }
}
