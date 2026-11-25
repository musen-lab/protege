package org.protege.ai.core.query;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.OptBoolean;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolException;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.List;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Reads named parents or children from explicit SubClassOf axioms, without inference. */
public final class ClassHierarchyTool implements AgentTool<ClassHierarchyTool.Arguments, ClassHierarchyTool.Result> {

    /** Selects one direction of the explicitly recorded subclass relation. */
    public enum Direction {
        /** Named superclasses on recorded subclass edges. */ PARENTS,
        /** Named subclasses on recorded subclass edges. */ CHILDREN
    }

    /**
     * Selects one direction of the recorded class hierarchy.
     * @param classIri class reference supplied as a full IRI
     * @param direction parents or children
     * @param includeImports whether to include loaded imports
     * @param limit maximum result rows, from 1 to 1000
     */
    public record Arguments(
            @JsonPropertyDescription("Full absolute class IRI; labels and ontology prefixes are not expanded.") OWLClass classIri,
            @JsonPropertyDescription("PARENTS or CHILDREN; follows one explicitly recorded subclass edge.") Direction direction,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum number of classes, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
    }

    /**
     * Distinct classes ordered by IRI. An unknown class or absent relation gives an empty list.
     * @param scope ontology and import scope queried
     * @param direction direction followed
     * @param classes related named classes
     * @param truncated whether additional classes were omitted
     */
    public record Result(Scope scope, Direction direction, List<Entity> classes, boolean truncated) {
        /** Copies the result list to keep returned values unchanged. */
        public Result {
            classes = List.copyOf(classes);
        }
    }

    static final AgentToolDefinition<Arguments, Result> DEFINITION = new AgentToolDefinition<>(
            "get_class_hierarchy",
            "List a class's direct named PARENTS or CHILDREN from explicit SubClassOf axioms. "
                    + "Use a full class IRI. Active ontology only by default; includeImports defaults to false. "
                    + "No reasoner, transitive traversal, equivalent-class expansion, or anonymous-expression extraction. "
                    + "Direct means a recorded edge, not a transitively reduced hierarchy. "
                    + "Returns class IRIs, types and labels ordered by IRI; no match returns an empty classes list. "
                    + "Limit defaults to 100, maximum 1000; truncated reports omitted classes.",
            Arguments.class, Result.class);

    private final Supplier<OWLOntology> activeOntology;

    /**
     * Uses the active ontology at invocation time rather than retaining the initially open one.
     * @param activeOntology supplies the currently selected ontology
     */
    public ClassHierarchyTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<Arguments, Result> getDefinition() {
        return DEFINITION;
    }

    @Override
    public Result execute(Arguments arguments) throws AgentToolException, InterruptedException {
        if (arguments.classIri() == null) {
            throw QueryContext.invalid("/classIri", "classIri must be a full absolute class IRI.");
        }
        QueryContext.iri(arguments.classIri().getIRI().toString(), "/classIri");
        if (arguments.direction() == null) {
            throw QueryContext.invalid("/direction", "direction must be PARENTS or CHILDREN.");
        }
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var results = new LimitedResults<Entity>(arguments.limit(), QueryContext.ENTITY_ORDER);
        for (var ontology : context.ontologies) {
            var axioms = arguments.direction() == Direction.PARENTS
                    ? ontology.getSubClassAxiomsForSubClass(arguments.classIri())
                    : ontology.getSubClassAxiomsForSuperClass(arguments.classIri());
            for (var axiom : axioms) {
                QueryContext.checkInterrupted();
                var related = arguments.direction() == Direction.PARENTS ? axiom.getSuperClass() : axiom.getSubClass();
                if (!related.isAnonymous()) {
                    results.add(context.describe(related.asOWLClass()));
                }
            }
        }
        return new Result(context.scope, arguments.direction(), results.values(), results.truncated());
    }
}
