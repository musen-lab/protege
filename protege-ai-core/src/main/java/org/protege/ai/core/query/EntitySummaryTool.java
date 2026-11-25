package org.protege.ai.core.query;

import org.protege.ai.api.*;
import org.semanticweb.owlapi.model.*;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Combines exact entity lookup, definitions, direct parents, and counts in one answer. */
public final class EntitySummaryTool implements AgentTool<QueryArguments.EntityQuery, EntitySummaryTool.Result> {
    /**
     * An exact-IRI summary; entity rows preserve distinct types at a punned IRI.
     * @param scope queried ontology scope
     * @param found whether the IRI has an entity type or axiom references
     * @param entities matching entity types and labels
     * @param definitions literal IAO or SKOS definitions with their sources
     * @param parents explicit named parents when the IRI identifies a class
     * @param axiomCount number of referencing axioms, counting each source separately
     * @param annotationCount number of annotation assertions on this IRI, per source
     * @param truncated whether any list was shortened
     */
    public record Result(Scope scope, boolean found, List<Entity> entities, List<Annotation> definitions,
                         List<Entity> parents, long axiomCount, long annotationCount, boolean truncated) {
        /** Copies the result lists. */
        public Result {
            entities = List.copyOf(entities);
            definitions = List.copyOf(definitions);
            parents = List.copyOf(parents);
        }
    }

    static final AgentToolDefinition<QueryArguments.EntityQuery, Result> DEFINITION = new AgentToolDefinition<>(
            "get_entity_summary", "Look up an exact full entityIri. Return all entity types at that IRI, rdfs:labels, "
            + "literal IAO:0000115/SKOS definitions, explicit named parents for classes, and complete reference counts. "
            + "No label resolution, inherited definitions, or reasoner. includeImports defaults to false. "
            + "Unknown IRI returns found=false and empty lists. limit defaults to 100, maximum 1000 per list; "
            + "truncated reports omissions. Entities/parents sort by IRI/type; definitions by property/value/source.",
            QueryArguments.EntityQuery.class, Result.class);
    private static final Set<String> DEFINITION_PROPERTIES = Set.of("http://purl.obolibrary.org/obo/IAO_0000115",
            "http://www.w3.org/2004/02/skos/core#definition");
    private final Supplier<OWLOntology> activeOntology;

    /**
     * Resolves the selected ontology once per call.
     * @param activeOntology supplies the selected ontology
     */
    public EntitySummaryTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<QueryArguments.EntityQuery, Result> getDefinition() { return DEFINITION; }

    @Override
    public Result execute(QueryArguments.EntityQuery arguments) throws AgentToolException, InterruptedException {
        var iri = QueryContext.iri(arguments.entityIri(), "/entityIri");
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var entities = new LimitedResults<Entity>(arguments.limit(), QueryContext.ENTITY_ORDER);
        var parents = new LimitedResults<Entity>(arguments.limit(), QueryContext.ENTITY_ORDER);
        var definitions = new LimitedResults<Annotation>(arguments.limit(), QuerySupport.ANNOTATION_ORDER);
        boolean found = false;
        long axiomCount = 0;
        long annotationCount = 0;
        for (var ontology : context.ontologies) {
            for (var entity : ontology.getEntitiesInSignature(iri)) {
                QueryContext.checkInterrupted();
                found = true;
                entities.add(context.describe(entity));
                if (entity.isOWLClass()) {
                    for (var axiom : ontology.getSubClassAxiomsForSubClass(entity.asOWLClass())) {
                        QueryContext.checkInterrupted();
                        if (!axiom.getSuperClass().isAnonymous()) {
                            parents.add(context.describe(axiom.getSuperClass().asOWLClass()));
                        }
                    }
                }
            }
            var references = QuerySupport.references(ontology, iri).iterator();
            while (references.hasNext()) {
                QueryContext.checkInterrupted();
                references.next();
                axiomCount++;
            }
            for (var annotation : ontology.getAnnotationAssertionAxioms(iri)) {
                QueryContext.checkInterrupted();
                annotationCount++;
                if (DEFINITION_PROPERTIES.contains(annotation.getProperty().getIRI().toString())
                        && annotation.getValue() instanceof OWLLiteral literal) {
                    definitions.add(new Annotation(annotation.getProperty().getIRI().toString(), QuerySupport.value(literal),
                            QueryContext.source(ontology)));
                }
            }
        }
        return new Result(context.scope, found || axiomCount > 0, entities.values(), definitions.values(), parents.values(), axiomCount,
                annotationCount, entities.truncated() || definitions.truncated() || parents.truncated());
    }
}
