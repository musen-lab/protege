package org.protege.ai.core.query;

import org.protege.ai.api.*;
import org.semanticweb.owlapi.model.*;

import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Describes the selected ontology and counts its recorded content. */
public final class OntologyInfoTool implements AgentTool<QueryArguments.OntologyQuery, OntologyInfoTool.Result> {
    /**
     * One count per OWL entity type; an entity is counted once per type across the scope.
     * @param type OWL entity type
     * @param count number of distinct entities
     */
    public record EntityCount(EntityKind type, long count) {
    }

    /**
     * A declared import; loaded means it is already available in the ontology manager.
     * @param source ontology declaring the import
     * @param iri import IRI
     * @param loaded whether the import is loaded
     */
    public record ImportEntry(OntologySource source, String iri, boolean loaded) {
    }

    /**
     * A prefix stored in a source ontology's document format.
     * @param source ontology providing the prefix
     * @param prefix prefix name, including the colon
     * @param namespace namespace IRI
     */
    public record PrefixEntry(OntologySource source, String prefix, String namespace) {
    }

    /**
     * Counts remain complete even when the metadata lists are shortened.
     * @param scope selected ontology and import choice
     * @param ontologyCount number of queried ontologies
     * @param axiomCount sum of local axiom counts; copies in different sources count separately
     * @param entityCounts distinct counts for all six entity types
     * @param imports declared imports in the queried scope
     * @param prefixes stored prefixes in the queried scope
     * @param truncated whether either metadata list was shortened
     */
    public record Result(Scope scope, int ontologyCount, long axiomCount, List<EntityCount> entityCounts,
                         List<ImportEntry> imports, List<PrefixEntry> prefixes, boolean truncated) {
        /** Copies every list to keep the returned information unchanged. */
        public Result {
            entityCounts = List.copyOf(entityCounts);
            imports = List.copyOf(imports);
            prefixes = List.copyOf(prefixes);
        }
    }

    static final AgentToolDefinition<QueryArguments.OntologyQuery, Result> DEFINITION = new AgentToolDefinition<>(
            "get_ontology_info", "Describe the active ontology: identifiers in scope, stored prefixes, declared imports "
            + "and complete entity/axiom counts. Recorded content only; no reasoner or network loading. "
            + "includeImports defaults to false. Counts deduplicate entities by IRI and type; axioms count per source. "
            + "limit defaults to 100, maximum 1000, separately for imports and prefixes; truncated reports omissions. "
            + "Metadata lists are sorted by source and name. Counts are never shortened.",
            QueryArguments.OntologyQuery.class, Result.class);
    private final Supplier<OWLOntology> activeOntology;

    /**
     * Follows the ontology selected at call time.
     * @param activeOntology supplies the selected ontology
     */
    public OntologyInfoTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<QueryArguments.OntologyQuery, Result> getDefinition() { return DEFINITION; }

    @Override
    public Result execute(QueryArguments.OntologyQuery arguments) throws AgentToolException, InterruptedException {
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        var seen = new java.util.HashSet<OWLEntity>();
        long[] totals = new long[EntityKind.values().length];
        for (var ontology : context.ontologies) {
            var signature = ontology.signature().iterator();
            while (signature.hasNext()) {
                QueryContext.checkInterrupted();
                var entity = signature.next();
                if (seen.add(entity)) { totals[QueryContext.kind(entity).ordinal()]++; }
            }
        }
        var counts = new java.util.ArrayList<EntityCount>();
        for (var kind : EntityKind.values()) {
            counts.add(new EntityCount(kind, totals[kind.ordinal()]));
        }
        var imports = new LimitedResults<ImportEntry>(arguments.limit(), Comparator.comparing(ImportEntry::source,
                QueryContext.SOURCE_ORDER).thenComparing(ImportEntry::iri));
        var prefixes = new LimitedResults<PrefixEntry>(arguments.limit(), Comparator.comparing(PrefixEntry::source,
                QueryContext.SOURCE_ORDER).thenComparing(PrefixEntry::prefix).thenComparing(PrefixEntry::namespace));
        long axioms = 0;
        for (var ontology : context.ontologies) {
            QueryContext.checkInterrupted();
            axioms += ontology.getAxiomCount();
            var source = QueryContext.source(ontology);
            for (var declaration : ontology.getImportsDeclarations()) {
                QueryContext.checkInterrupted();
                imports.add(new ImportEntry(source, declaration.getIRI().toString(),
                        ontology.getOWLOntologyManager().getImportedOntology(declaration) != null));
            }
            var format = ontology.getFormat();
            if (format != null && format.isPrefixOWLDocumentFormat()) {
                for (var entry : format.asPrefixOWLDocumentFormat().getPrefixName2PrefixMap().entrySet()) {
                    QueryContext.checkInterrupted();
                    prefixes.add(new PrefixEntry(source, entry.getKey(), entry.getValue()));
                }
            }
        }
        return new Result(context.scope, context.ontologies.size(), axioms, counts, imports.values(), prefixes.values(),
                imports.truncated() || prefixes.truncated());
    }
}
