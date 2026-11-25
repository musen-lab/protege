package org.protege.ai.core.query;

import org.protege.ai.api.*;
import org.semanticweb.owlapi.model.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Reads restrictions inside a class's recorded superclass and equivalent-class expressions. */
public final class ClassRestrictionsTool implements AgentTool<QueryArguments.ClassQuery, ClassRestrictionsTool.Result> {
    /**
     * A restriction occurrence with its nesting context and complete source axiom.
     * @param kind OWL restriction type
     * @param propertyIri full property IRI
     * @param inverseProperty whether the property is inverted
     * @param filler class or data-range filler, when applicable
     * @param cardinality cardinality number, or null for other restrictions
     * @param value literal or individual for a has-value restriction, otherwise null
     * @param path nesting path; union, complement and filler steps retain their context
     * @param axiom source axiom; nested restrictions are not separate unconditional statements
     */
    public record Restriction(String kind, String propertyIri, boolean inverseProperty,
            @ToolNullable Expression filler, @ToolNullable Integer cardinality, @ToolNullable AnnotationValue value,
            List<String> path, Axiom axiom) {
        /** Copies the nesting path. */
        public Restriction { path = List.copyOf(path); }
    }

    /**
     * Restriction occurrences, ordered by source axiom and nesting path.
     * @param scope queried ontology scope
     * @param restrictions recorded restriction occurrences
     * @param truncated whether additional occurrences were omitted
     */
    public record Result(Scope scope, List<Restriction> restrictions, boolean truncated) {
        /** Copies the result list. */
        public Result { restrictions = List.copyOf(restrictions); }
    }

    static final AgentToolDefinition<QueryArguments.ClassQuery, Result> DEFINITION = new AgentToolDefinition<>(
            "get_class_restrictions", "Read object/data restrictions inside explicit superclasses and equivalent "
            + "expressions of classIri. Return kind, property IRI/inverse flag, filler, cardinality or has-value, "
            + "nesting path and full source axiom. Union/complement/filler paths are contextual, not unconditional "
            + "restrictions on the queried class. No inherited restrictions or reasoner. includeImports defaults "
            + "to false. Unknown class returns an empty list. limit defaults to 100, maximum 1000 occurrences; "
            + "truncated reports omissions. Sorts by source axiom and path.", QueryArguments.ClassQuery.class, Result.class);
    private static final Comparator<Restriction> ORDER = Comparator.comparing(Restriction::axiom, QuerySupport.AXIOM_ORDER)
            .thenComparing(r -> String.join("/", r.path()));
    private record Node(OWLClassExpression expression, List<String> path) {
    }
    private final Supplier<OWLOntology> activeOntology;

    /**
     * Resolves the selected ontology once for the whole query.
     * @param activeOntology supplies the selected ontology
     */
    public ClassRestrictionsTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<QueryArguments.ClassQuery, Result> getDefinition() { return DEFINITION; }

    @Override
    public Result execute(QueryArguments.ClassQuery arguments) throws AgentToolException, InterruptedException {
        QuerySupport.requireClass(arguments.classIri());
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var results = new LimitedResults<Restriction>(arguments.limit(), ORDER);
        for (var ontology : context.ontologies) {
            for (var axiom : ontology.getSubClassAxiomsForSubClass(arguments.classIri())) {
                walk(axiom.getSuperClass(), List.of("SUPERCLASS"), QuerySupport.axiom(axiom, ontology), results);
            }
            for (var axiom : ontology.getEquivalentClassesAxioms(arguments.classIri())) {
                var expressions = axiom.getClassExpressions().stream().sorted().toList();
                for (int i = 0; i < expressions.size(); i++) {
                    if (!expressions.get(i).equals(arguments.classIri())) {
                        walk(expressions.get(i), List.of("EQUIVALENT[" + i + "]"), QuerySupport.axiom(axiom, ontology), results);
                    }
                }
            }
        }
        return new Result(context.scope, results.values(), results.truncated());
    }

    private void walk(OWLClassExpression expression, List<String> path, Axiom axiom,
                      LimitedResults<Restriction> results) throws InterruptedException {
        var pending = new ArrayDeque<Node>();
        pending.push(new Node(expression, path));
        while (!pending.isEmpty()) {
            QueryContext.checkInterrupted();
            var node = pending.pop();
            var current = node.expression();
            if (current instanceof OWLRestriction restriction) {
                Expression filler = restriction instanceof OWLQuantifiedRestriction<?> q ? QuerySupport.expression(q.getFiller()) : null;
                Integer cardinality = restriction instanceof OWLCardinalityRestriction<?> c ? c.getCardinality() : null;
                AnnotationValue value = restriction instanceof OWLHasValueRestriction<?> v ? QuerySupport.value(v.getFiller()) : null;
                results.add(new Restriction(current.getClassExpressionType().getName(), QuerySupport.propertyIri(restriction.getProperty()),
                        QuerySupport.inverse(restriction.getProperty()), filler, cardinality, value, node.path(), axiom));
                if (restriction instanceof OWLQuantifiedRestriction<?> q && q.getFiller() instanceof OWLClassExpression nested) {
                    pending.push(new Node(nested, path(node.path(), "FILLER")));
                }
            } else if (current instanceof OWLNaryBooleanClassExpression nary) {
                var operands = nary.getOperands().stream().sorted().toList();
                for (int i = operands.size() - 1; i >= 0; i--) {
                    pending.push(new Node(operands.get(i), path(node.path(), current.getClassExpressionType().getName() + "[" + i + "]")));
                }
            } else if (current instanceof OWLObjectComplementOf complement) {
                pending.push(new Node(complement.getOperand(), path(node.path(), "COMPLEMENT")));
            }
        }
    }

    private List<String> path(List<String> parent, String step) {
        var path = new ArrayList<>(parent);
        path.add(step);
        return List.copyOf(path);
    }
}
