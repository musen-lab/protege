package org.protege.ai.core.query;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.OptBoolean;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolException;
import org.semanticweb.owlapi.model.*;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Reads annotation assertions on an IRI, retaining value kinds and source ontologies. */
public final class GetAnnotationsTool implements AgentTool<GetAnnotationsTool.Arguments, GetAnnotationsTool.Result> {

    /**
     * Selects annotation assertions on an IRI.
     * @param entityIri full subject IRI
     * @param propertyIris full property IRIs to include; empty means all properties
     * @param includeImports whether to include loaded imports
     * @param limit maximum result rows, from 1 to 1000
     */
    public record Arguments(
            @JsonPropertyDescription("Full absolute subject IRI; labels and ontology prefixes are not expanded.") String entityIri,
            @JsonPropertyDescription("Full annotation-property IRIs to include; empty means all properties.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[]") List<String> propertyIris,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum number of annotation rows, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
        /** Copies the property filter so callers cannot change it during execution. */
        public Arguments {
            propertyIris = List.copyOf(propertyIris);
        }
    }

    /**
     * One row per distinct property, value and source, ordered by those fields.
     * @param scope ontology and import scope queried
     * @param annotations matching annotation assertions
     * @param truncated whether additional rows were omitted
     */
    public record Result(Scope scope, List<Annotation> annotations, boolean truncated) {
        /** Copies the result list to keep returned values unchanged. */
        public Result {
            annotations = List.copyOf(annotations);
        }
    }

    static final AgentToolDefinition<Arguments, Result> DEFINITION = new AgentToolDefinition<>(
            "get_annotations",
            "Read recorded annotation assertions whose subject is entityIri, a full IRI. "
                    + "Includes labels, definitions, synonyms and other properties; empty propertyIris means all. "
                    + "Preserves property IRIs, literal lexical values, language tags, datatypes, IRI values "
                    + "and anonymous-node references, with source ontology identity. "
                    + "Does not include ontology annotations or annotations attached to axioms. No reasoner. "
                    + "Active ontology only by default; includeImports defaults to false. "
                    + "No match returns an empty annotations list. Limit defaults to 100, maximum 1000; "
                    + "truncated reports omitted rows. Ordered by property, value and source.",
            Arguments.class, Result.class);

    private static final Comparator<String> NULLABLE_TEXT = Comparator.nullsFirst(Comparator.naturalOrder());
    private static final Comparator<Annotation> ORDER = Comparator.comparing(Annotation::propertyIri)
            .thenComparing(a -> a.value().kind()).thenComparing(a -> a.value().value())
            .thenComparing(a -> a.value().language(), NULLABLE_TEXT)
            .thenComparing(a -> a.value().datatypeIri(), NULLABLE_TEXT)
            .thenComparing(Annotation::source, QueryContext.SOURCE_ORDER);

    private final Supplier<OWLOntology> activeOntology;

    /**
     * Resolves the active ontology separately for each invocation.
     * @param activeOntology supplies the currently selected ontology
     */
    public GetAnnotationsTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<Arguments, Result> getDefinition() {
        return DEFINITION;
    }

    @Override
    public Result execute(Arguments arguments) throws AgentToolException, InterruptedException {
        var iri = QueryContext.iri(arguments.entityIri(), "/entityIri");
        var properties = new HashSet<IRI>();
        for (int i = 0; i < arguments.propertyIris().size(); i++) {
            properties.add(QueryContext.iri(arguments.propertyIris().get(i), "/propertyIris/" + i));
        }
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var results = new LimitedResults<Annotation>(arguments.limit(), ORDER);
        for (var ontology : context.ontologies) {
            var source = QueryContext.source(ontology);
            for (var axiom : ontology.getAnnotationAssertionAxioms(iri)) {
                QueryContext.checkInterrupted();
                if (properties.isEmpty() || properties.contains(axiom.getProperty().getIRI())) {
                    results.add(new Annotation(axiom.getProperty().getIRI().toString(), value(axiom.getValue()), source));
                }
            }
        }
        return new Result(context.scope, results.values(), results.truncated());
    }

    private AnnotationValue value(OWLAnnotationValue value) {
        if (value instanceof OWLLiteral literal) {
            return new AnnotationValue(ValueKind.LITERAL, literal.getLiteral(),
                    literal.getDatatype().getIRI().toString(), literal.getLang());
        }
        if (value instanceof IRI iri) {
            return new AnnotationValue(ValueKind.IRI, iri.toString(), null, null);
        }
        var individual = (OWLAnonymousIndividual) value;
        return new AnnotationValue(ValueKind.ANONYMOUS, individual.getID().getID(), null, null);
    }
}
