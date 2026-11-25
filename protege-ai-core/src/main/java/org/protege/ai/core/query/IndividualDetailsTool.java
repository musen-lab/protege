package org.protege.ai.core.query;

import org.protege.ai.api.*;
import org.semanticweb.owlapi.model.*;

import java.util.List;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Reads a named individual's types and positive outgoing property assertions. */
public final class IndividualDetailsTool implements AgentTool<QueryArguments.IndividualQuery, IndividualDetailsTool.Result> {
    /**
     * An individual's recorded assertions; unknown individuals give empty lists.
     * @param scope queried ontology scope
     * @param individuals matching named individual with labels, or an empty list
     * @param facts type and property assertions with their source axioms
     * @param truncated whether additional facts were omitted
     */
    public record Result(Scope scope, List<Entity> individuals, List<Fact> facts, boolean truncated) {
        /** Copies the result lists. */
        public Result {
            individuals = List.copyOf(individuals);
            facts = List.copyOf(facts);
        }
    }

    static final AgentToolDefinition<QueryArguments.IndividualQuery, Result> DEFINITION = new AgentToolDefinition<>(
            "get_individual_details", "Read a named individual's recorded class types and positive outgoing object/data "
            + "property assertions. Preserve complex class expressions, inverse properties, anonymous objects, literal "
            + "text, datatypes, languages, and source axioms. No incoming links, negative assertions, sameAs expansion, "
            + "or reasoner. includeImports defaults to false. Unknown individual returns empty lists. limit defaults "
            + "to 100, maximum 1000 facts; truncated reports omissions. Facts sort by relation, property, value and source.",
            QueryArguments.IndividualQuery.class, Result.class);
    private final Supplier<OWLOntology> activeOntology;

    /**
     * Resolves the selected ontology when called.
     * @param activeOntology supplies the selected ontology
     */
    public IndividualDetailsTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<QueryArguments.IndividualQuery, Result> getDefinition() { return DEFINITION; }

    @Override
    public Result execute(QueryArguments.IndividualQuery arguments) throws AgentToolException, InterruptedException {
        var iri = QueryContext.iri(arguments.individualIri(), "/individualIri");
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var facts = new LimitedResults<Fact>(arguments.limit(), QuerySupport.FACT_ORDER);
        Entity individual = null;
        for (var ontology : context.ontologies) {
            for (var entity : ontology.getEntitiesInSignature(iri)) {
                if (entity.isOWLNamedIndividual()) {
                    var named = entity.asOWLNamedIndividual();
                    individual = context.describe(named);
                    for (var axiom : ontology.getClassAssertionAxioms(named)) {
                        QueryContext.checkInterrupted();
                        facts.add(new Fact("TYPE", null, false, QuerySupport.expression(axiom.getClassExpression()), null,
                                QuerySupport.axiom(axiom, ontology)));
                    }
                    for (var axiom : ontology.getObjectPropertyAssertionAxioms(named)) {
                        QueryContext.checkInterrupted();
                        facts.add(new Fact("OBJECT_VALUE", QuerySupport.propertyIri(axiom.getProperty()),
                                QuerySupport.inverse(axiom.getProperty()), null, QuerySupport.value(axiom.getObject()),
                                QuerySupport.axiom(axiom, ontology)));
                    }
                    for (var axiom : ontology.getDataPropertyAssertionAxioms(named)) {
                        QueryContext.checkInterrupted();
                        facts.add(new Fact("DATA_VALUE", QuerySupport.propertyIri(axiom.getProperty()), false, null,
                                QuerySupport.value(axiom.getObject()), QuerySupport.axiom(axiom, ontology)));
                    }
                }
            }
        }
        return new Result(context.scope, individual == null ? List.of() : List.of(individual), facts.values(), facts.truncated());
    }
}
