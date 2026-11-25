package org.protege.ai.core.query;

import org.protege.ai.api.*;
import org.semanticweb.owlapi.model.*;

import java.util.List;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Reads property domains, ranges, inverses, characteristics, and direct hierarchy edges. */
public final class PropertyDetailsTool implements AgentTool<QueryArguments.PropertyQuery, PropertyDetailsTool.Result> {
    /**
     * All property types at the requested IRI and their recorded details.
     * @param scope queried ontology scope
     * @param properties object, data, or annotation properties with labels
     * @param facts recorded property relationships and characteristics
     * @param truncated whether either list was shortened
     */
    public record Result(Scope scope, List<Entity> properties, List<Fact> facts, boolean truncated) {
        /** Copies the result lists. */
        public Result {
            properties = List.copyOf(properties);
            facts = List.copyOf(facts);
        }
    }

    static final AgentToolDefinition<QueryArguments.PropertyQuery, Result> DEFINITION = new AgentToolDefinition<>(
            "get_property_details", "Read recorded domains, ranges, inverse properties, characteristics and direct "
            + "super/subproperties at propertyIri. Handles object, data and annotation properties, retaining complex "
            + "expressions and source axioms. No inherited domains/ranges, property chains, equivalence expansion "
            + "or reasoner. includeImports defaults to false. Unknown property returns empty lists. limit defaults "
            + "to 100, maximum 1000 per list; truncated reports omissions. Properties sort by IRI/type; facts "
            + "by relation, property, expression and source.", QueryArguments.PropertyQuery.class, Result.class);
    private final Supplier<OWLOntology> activeOntology;

    /**
     * Uses the ontology selected at call time.
     * @param activeOntology supplies the selected ontology
     */
    public PropertyDetailsTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<QueryArguments.PropertyQuery, Result> getDefinition() { return DEFINITION; }

    @Override
    public Result execute(QueryArguments.PropertyQuery arguments) throws AgentToolException, InterruptedException {
        var iri = QueryContext.iri(arguments.propertyIri(), "/propertyIri");
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var properties = new LimitedResults<Entity>(arguments.limit(), QueryContext.ENTITY_ORDER);
        var facts = new LimitedResults<Fact>(arguments.limit(), QuerySupport.FACT_ORDER);
        for (var ontology : context.ontologies) {
            for (var entity : ontology.getEntitiesInSignature(iri)) {
                QueryContext.checkInterrupted();
                if (entity instanceof OWLPropertyExpression property) {
                    properties.add(context.describe(entity));
                    for (var axiom : ontology.getReferencingAxioms(entity)) {
                        QueryContext.checkInterrupted();
                        Fact fact = detail(axiom, property, ontology);
                        if (fact != null) { facts.add(fact); }
                    }
                }
            }
        }
        return new Result(context.scope, properties.values(), facts.values(), properties.truncated() || facts.truncated());
    }

    private Fact detail(OWLAxiom axiom, OWLPropertyExpression property, OWLOntology ontology) {
        return switch (axiom) {
            case OWLObjectPropertyDomainAxiom a when a.getProperty().equals(property) -> fact("DOMAIN", property, a.getDomain(), axiom, ontology);
            case OWLDataPropertyDomainAxiom a when a.getProperty().equals(property) -> fact("DOMAIN", property, a.getDomain(), axiom, ontology);
            case OWLAnnotationPropertyDomainAxiom a when a.getProperty().equals(property) -> fact("DOMAIN", property, a.getDomain(), axiom, ontology);
            case OWLObjectPropertyRangeAxiom a when a.getProperty().equals(property) -> fact("RANGE", property, a.getRange(), axiom, ontology);
            case OWLDataPropertyRangeAxiom a when a.getProperty().equals(property) -> fact("RANGE", property, a.getRange(), axiom, ontology);
            case OWLAnnotationPropertyRangeAxiom a when a.getProperty().equals(property) -> fact("RANGE", property, a.getRange(), axiom, ontology);
            case OWLInverseObjectPropertiesAxiom a when a.getFirstProperty().equals(property) -> fact("INVERSE", property, a.getSecondProperty(), axiom, ontology);
            case OWLInverseObjectPropertiesAxiom a when a.getSecondProperty().equals(property) -> fact("INVERSE", property, a.getFirstProperty(), axiom, ontology);
            case OWLSubPropertyAxiom<?> a when a.getSubProperty().equals(property) -> fact("SUPERPROPERTY", property, a.getSuperProperty(), axiom, ontology);
            case OWLSubPropertyAxiom<?> a when a.getSuperProperty().equals(property) -> fact("SUBPROPERTY", property, a.getSubProperty(), axiom, ontology);
            case OWLSubAnnotationPropertyOfAxiom a when a.getSubProperty().equals(property) -> fact("SUPERPROPERTY", property, a.getSuperProperty(), axiom, ontology);
            case OWLSubAnnotationPropertyOfAxiom a when a.getSuperProperty().equals(property) -> fact("SUBPROPERTY", property, a.getSubProperty(), axiom, ontology);
            case OWLObjectPropertyCharacteristicAxiom a when a.getProperty().equals(property) -> fact(a.getAxiomType().getName(), property, null, axiom, ontology);
            case OWLFunctionalDataPropertyAxiom a when a.getProperty().equals(property) -> fact(a.getAxiomType().getName(), property, null, axiom, ontology);
            default -> null;
        };
    }

    private Fact fact(String relation, OWLPropertyExpression property, OWLObject expression,
                      OWLAxiom axiom, OWLOntology ontology) {
        return new Fact(relation, QuerySupport.propertyIri(property), QuerySupport.inverse(property),
                expression == null ? null : QuerySupport.expression(expression), null, QuerySupport.axiom(axiom, ontology));
    }
}
