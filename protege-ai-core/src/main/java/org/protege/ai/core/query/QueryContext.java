package org.protege.ai.core.query;

import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.AgentToolResult.ErrorDetail;
import org.semanticweb.owlapi.model.*;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Supplier;

import static org.protege.ai.core.query.QueryResults.*;

/** Resolves the active ontology once and supplies shared query rules for one call. */
final class QueryContext {

    static final Comparator<Entity> ENTITY_ORDER = Comparator.comparing(Entity::iri).thenComparing(Entity::type);
    static final Comparator<OntologySource> SOURCE_ORDER = Comparator.comparing(OntologySource::documentIri)
            .thenComparing(OntologySource::ontologyIri, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(OntologySource::versionIri, Comparator.nullsFirst(Comparator.naturalOrder()));
    static final Comparator<LiteralValue> LITERAL_ORDER = Comparator.comparing(LiteralValue::value)
            .thenComparing(LiteralValue::language).thenComparing(LiteralValue::datatypeIri);

    final List<OWLOntology> ontologies;
    final Scope scope;

    QueryContext(Supplier<OWLOntology> activeOntology, boolean includeImports, int limit)
            throws AgentToolException, InterruptedException {
        checkInterrupted();
        if (limit < 1 || limit > 1000) {
            throw invalid("/limit", "limit must be between 1 and 1000.");
        }
        OWLOntology active = activeOntology.get();
        checkInterrupted();
        if (active == null) {
            throw new AgentToolException("NO_ACTIVE_ONTOLOGY", "Open an ontology before calling this tool.");
        }
        scope = new Scope(source(active), includeImports, "ASSERTED");
        ontologies = includeImports
                ? active.getImportsClosure().stream().sorted(Comparator.comparing(o -> source(o), SOURCE_ORDER)).toList()
                : List.of(active);
    }

    static Supplier<OWLOntology> requireSupplier(Supplier<OWLOntology> supplier) {
        return Objects.requireNonNull(supplier);
    }

    static IRI iri(String value, String field) throws AgentToolException {
        try {
            if (value == null || !new URI(value).isAbsolute()) {
                throw invalid(field, "Use a full, absolute IRI; labels and prefixed names are not expanded.");
            }
            return IRI.create(value);
        } catch (URISyntaxException | IllegalArgumentException exception) {
            throw invalid(field, "Use a valid absolute IRI.");
        }
    }

    static AgentToolException invalid(String field, String message) {
        return new AgentToolException("INVALID_ARGUMENT", message, List.of(new ErrorDetail(field, message)));
    }

    static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Ontology query interrupted");
        }
    }

    static OntologySource source(OWLOntology ontology) {
        var id = ontology.getOntologyID();
        return new OntologySource(id.getOntologyIRI().map(IRI::toString).orElse(null),
                id.getVersionIRI().map(IRI::toString).orElse(null),
                ontology.getOWLOntologyManager().getOntologyDocumentIRI(ontology).toString());
    }

    static EntityKind kind(OWLEntity entity) {
        if (entity.isOWLClass()) { return EntityKind.CLASS; }
        if (entity.isOWLObjectProperty()) { return EntityKind.OBJECT_PROPERTY; }
        if (entity.isOWLDataProperty()) { return EntityKind.DATA_PROPERTY; }
        if (entity.isOWLAnnotationProperty()) { return EntityKind.ANNOTATION_PROPERTY; }
        if (entity.isOWLNamedIndividual()) { return EntityKind.NAMED_INDIVIDUAL; }
        return EntityKind.DATATYPE;
    }

    Entity describe(OWLEntity entity) throws InterruptedException {
        var labels = new TreeSet<>(LITERAL_ORDER);
        for (var ontology : ontologies) {
            checkInterrupted();
            for (var axiom : ontology.getAnnotationAssertionAxioms(entity.getIRI())) {
                if (axiom.getProperty().isLabel() && axiom.getValue() instanceof OWLLiteral literal) {
                    labels.add(new LiteralValue(literal.getLiteral(), literal.getDatatype().getIRI().toString(),
                            literal.getLang()));
                }
            }
        }
        return new Entity(entity.getIRI().toString(), kind(entity), List.copyOf(labels));
    }
}
