package org.protege.ai.core.query;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.OptBoolean;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolException;
import org.semanticweb.owlapi.functional.renderer.FunctionalSyntaxObjectRenderer;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.util.DefaultPrefixManager;

import java.io.StringWriter;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Reads recorded axioms mentioning an entity IRI, including annotation subjects and values. */
public final class GetEntityAxiomsTool implements AgentTool<GetEntityAxiomsTool.Arguments, GetEntityAxiomsTool.Result> {

    /**
     * Selects axiom references across all entity types sharing an IRI.
     * @param entityIri full entity IRI, without prefix expansion
     * @param includeImports whether to include loaded imports
     * @param limit maximum result rows, from 1 to 1000
     */
    public record Arguments(
            @JsonPropertyDescription("Full absolute entity IRI, across all entity types at that IRI.") String entityIri,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum number of axiom rows, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
    }

    /**
     * Rows are ordered by axiom text and source; the same axiom in two sources has two rows.
     * @param scope ontology and import scope queried
     * @param axioms referencing axioms with their sources
     * @param truncated whether additional rows were omitted
     */
    public record Result(Scope scope, List<Axiom> axioms, boolean truncated) {
        /** Copies the result list to keep returned values unchanged. */
        public Result {
            axioms = List.copyOf(axioms);
        }
    }

    static final AgentToolDefinition<Arguments, Result> DEFINITION = new AgentToolDefinition<>(
            "get_entity_axioms",
            "Read recorded OWL axioms mentioning entityIri, a full IRI, across all entity types at that IRI. "
                    + "Includes restrictions, class definitions, declarations, and annotation assertions with that "
                    + "IRI as subject or value. Does not search literal text or return ontology header annotations. "
                    + "Returns axiom type, OWL Functional Syntax with full IRIs, and source ontology identity. "
                    + "Active ontology only by default; includeImports defaults to false. No reasoner. "
                    + "No match returns an empty axioms list. Limit defaults to 100, maximum 1000; truncated "
                    + "reports omitted rows. Ordered by axiom text and source; duplicate sources remain visible.",
            Arguments.class, Result.class);

    private static final Comparator<Axiom> ORDER = Comparator.comparing(Axiom::functionalSyntax)
            .thenComparing(Axiom::source, QueryContext.SOURCE_ORDER);
    private final Supplier<OWLOntology> activeOntology;

    /**
     * Uses the ontology selected when a call starts, not the ontology open during registration.
     * @param activeOntology supplies the currently selected ontology
     */
    public GetEntityAxiomsTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<Arguments, Result> getDefinition() {
        return DEFINITION;
    }

    @Override
    public Result execute(Arguments arguments) throws AgentToolException, InterruptedException {
        var iri = QueryContext.iri(arguments.entityIri(), "/entityIri");
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var results = new LimitedResults<Axiom>(arguments.limit(), ORDER);
        for (var ontology : context.ontologies) {
            var source = QueryContext.source(ontology);
            for (var entity : ontology.getEntitiesInSignature(iri)) {
                for (var axiom : ontology.getReferencingAxioms(entity)) {
                    add(results, axiom, source);
                }
            }
            // IRI references also cover annotation subjects and values, which are not typed entities.
            for (var axiom : ontology.getReferencingAxioms(iri)) {
                add(results, axiom, source);
            }
        }
        return new Result(context.scope, results.values(), results.truncated());
    }

    private void add(LimitedResults<Axiom> results, OWLAxiom axiom, OntologySource source)
            throws InterruptedException {
        QueryContext.checkInterrupted();
        var writer = new StringWriter();
        var renderer = new FunctionalSyntaxObjectRenderer(null, writer);
        var prefixes = new DefaultPrefixManager();
        prefixes.clear();
        renderer.setPrefixManager(prefixes);
        axiom.accept(renderer);
        results.add(new Axiom(axiom.getAxiomType().getName(), writer.toString(), source));
    }
}
