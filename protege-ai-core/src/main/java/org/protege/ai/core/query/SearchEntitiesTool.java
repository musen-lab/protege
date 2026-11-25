package org.protege.ai.core.query;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.OptBoolean;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolException;
import org.semanticweb.owlapi.model.*;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Finds entities by identifier, label, or common synonym annotations without using a reasoner. */
public final class SearchEntitiesTool implements AgentTool<SearchEntitiesTool.Arguments, SearchEntitiesTool.Result> {

    /** Searches text literally, without interpreting regular expressions or wildcards. */
    public enum MatchMode {
        /** Matches a whole identifier or annotation value. */ EXACT,
        /** Matches text occurring anywhere in a value. */ CONTAINS
    }

    /**
     * Selects the text, entity types, and ontology scope to search.
     * @param query nonblank search text
     * @param entityTypes types to include; empty includes every type
     * @param matchMode whole-value or substring matching
     * @param includeImports whether to include loaded imports
     * @param limit maximum result rows, from 1 to 1000
     */
    public record Arguments(
            @JsonPropertyDescription("Nonblank label, synonym, full IRI, or IRI local name. Matching ignores case.") String query,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[]") List<EntityKind> entityTypes,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"CONTAINS\"") MatchMode matchMode,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "false") boolean includeImports,
            @JsonPropertyDescription("Maximum number of entities, from 1 to 1000.")
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "100") int limit) {
        /** Copies the type filter so callers cannot change it during execution. */
        public Arguments {
            entityTypes = List.copyOf(entityTypes);
        }
    }

    /**
     * Entities are distinct by IRI and type, ordered by those fields; shared labels stay separate.
     * @param scope ontology and import scope queried
     * @param entities matching entities
     * @param truncated whether additional distinct matches were omitted
     */
    public record Result(Scope scope, List<Entity> entities, boolean truncated) {
        /** Copies the result list to keep returned values unchanged. */
        public Result {
            entities = List.copyOf(entities);
        }
    }

    static final AgentToolDefinition<Arguments, Result> DEFINITION = new AgentToolDefinition<>(
            "search_entities",
            "Find entities by full IRI, local name, rdfs:label, SKOS prefLabel/altLabel/hiddenLabel, or OBO synonyms "
                    + "(hasExactSynonym, hasBroadSynonym, hasNarrowSynonym, hasRelatedSynonym). "
                    + "Case-insensitive literal EXACT or CONTAINS matching; no prefix expansion. "
                    + "Queries recorded statements in the active ontology; includeImports defaults to false. "
                    + "Returns full IRIs, entity types and rdfs:label literals; preserves ambiguous matches. "
                    + "No reasoner. No match returns an empty entities list. Limit defaults to 100, maximum 1000; "
                    + "truncated reports omitted results. Results are ordered by IRI and type.",
            Arguments.class, Result.class);

    private static final Set<String> SEARCH_PROPERTIES = Set.of(
            "http://www.w3.org/2000/01/rdf-schema#label",
            "http://www.w3.org/2004/02/skos/core#prefLabel",
            "http://www.w3.org/2004/02/skos/core#altLabel",
            "http://www.w3.org/2004/02/skos/core#hiddenLabel",
            "http://www.geneontology.org/formats/oboInOwl#hasExactSynonym",
            "http://www.geneontology.org/formats/oboInOwl#hasBroadSynonym",
            "http://www.geneontology.org/formats/oboInOwl#hasNarrowSynonym",
            "http://www.geneontology.org/formats/oboInOwl#hasRelatedSynonym");

    private final Supplier<OWLOntology> activeOntology;

    /**
     * The supplier is read once per call, so the tool follows active-ontology changes.
     * @param activeOntology supplies the currently selected ontology
     */
    public SearchEntitiesTool(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = QueryContext.requireSupplier(activeOntology);
    }

    @Override
    public AgentToolDefinition<Arguments, Result> getDefinition() {
        return DEFINITION;
    }

    @Override
    public Result execute(Arguments arguments) throws AgentToolException, InterruptedException {
        if (arguments.query() == null || arguments.query().isBlank()) {
            throw QueryContext.invalid("/query", "query must not be blank.");
        }
        if (arguments.matchMode() == null) {
            throw QueryContext.invalid("/matchMode", "matchMode must be EXACT or CONTAINS.");
        }
        var context = new QueryContext(activeOntology, arguments.includeImports(), arguments.limit());
        String query = arguments.query().strip().toLowerCase(Locale.ROOT);
        var results = new LimitedResults<Entity>(arguments.limit(), QueryContext.ENTITY_ORDER);
        for (var ontology : context.ontologies) {
            var entities = ontology.signature().iterator();
            while (entities.hasNext()) {
                QueryContext.checkInterrupted();
                var entity = entities.next();
                if ((arguments.entityTypes().isEmpty() || arguments.entityTypes().contains(QueryContext.kind(entity)))
                        && matches(entity, query, arguments.matchMode(), context)) {
                    results.add(context.describe(entity));
                }
            }
        }
        return new Result(context.scope, results.values(), results.truncated());
    }

    private boolean matches(OWLEntity entity, String query, MatchMode mode, QueryContext context)
            throws InterruptedException {
        String iri = entity.getIRI().toString();
        int split = Math.max(iri.lastIndexOf('#'), Math.max(iri.lastIndexOf('/'), iri.lastIndexOf(':')));
        if (matchesText(iri, query, mode) || matchesText(iri.substring(split + 1), query, mode)) {
            return true;
        }
        for (var ontology : context.ontologies) {
            QueryContext.checkInterrupted();
            for (var axiom : ontology.getAnnotationAssertionAxioms(entity.getIRI())) {
                if (SEARCH_PROPERTIES.contains(axiom.getProperty().getIRI().toString())
                        && axiom.getValue() instanceof OWLLiteral literal
                        && matchesText(literal.getLiteral(), query, mode)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean matchesText(String value, String query, MatchMode mode) {
        String lower = value.toLowerCase(Locale.ROOT);
        return mode == MatchMode.EXACT ? lower.equals(query) : lower.contains(query);
    }
}
