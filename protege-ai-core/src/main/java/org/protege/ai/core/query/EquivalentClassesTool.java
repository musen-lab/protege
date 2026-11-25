package org.protege.ai.core.query;

import org.protege.ai.api.*;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.List;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Reads other expressions in EquivalentClasses axioms that directly contain the selected class. */
public final class EquivalentClassesTool implements AgentTool<QueryArguments.ClassQuery, EquivalentClassesTool.Result> {
    /**
     * Recorded equivalents; complete axioms retain n-ary equivalence and source information.
     * @param scope queried ontology scope
     * @param equivalents named classes and anonymous expressions
     * @param truncated whether additional rows were omitted
     */
    public record Result(Scope scope, List<Fact> equivalents, boolean truncated) {
        /** Copies the result list. */
        public Result { equivalents = List.copyOf(equivalents); }
    }

    static final AgentToolDefinition<QueryArguments.ClassQuery, Result> DEFINITION = new AgentToolDefinition<>(
            "get_equivalent_classes", "Read recorded EquivalentClasses axioms directly containing classIri as a named "
            + "operand. Return each other named class or anonymous expression, full OWL syntax, original axiom and source. "
            + "No transitive equivalence, nested-name matching, or reasoner. includeImports defaults to false. "
            + "Unknown class returns an empty equivalents list. limit defaults to 100, maximum 1000; truncated "
            + "reports omitted rows. Rows sort by expression, axiom text and source.", QueryArguments.ClassQuery.class, Result.class);
    private final Supplier<OWLOntology> activeOntology;

    /**
     * Uses the class statements in the selected ontology.
     * @param activeOntology supplies the selected ontology
     */
    public EquivalentClassesTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<QueryArguments.ClassQuery, Result> getDefinition() { return DEFINITION; }

    @Override
    public Result execute(QueryArguments.ClassQuery arguments) throws AgentToolException, InterruptedException {
        QuerySupport.requireClass(arguments.classIri());
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var results = new LimitedResults<Fact>(arguments.limit(), QuerySupport.FACT_ORDER);
        for (var ontology : context.ontologies) {
            for (var axiom : ontology.getEquivalentClassesAxioms(arguments.classIri())) {
                for (var expression : axiom.getClassExpressions()) {
                    QueryContext.checkInterrupted();
                    if (!expression.equals(arguments.classIri())) {
                        results.add(new Fact("EQUIVALENT", null, false, QuerySupport.expression(expression), null,
                                QuerySupport.axiom(axiom, ontology)));
                    }
                }
            }
        }
        return new Result(context.scope, results.values(), results.truncated());
    }
}
