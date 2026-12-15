package org.protege.ai.kit.tools;

import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.ErrorCode;
import org.protege.editor.owl.model.util.OboUtilities;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.parameters.Imports;

import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

final class OntologyEntities {

    private static final Comparator<EntityResults.Entity> ENTITY_ORDER = Comparator
            .comparing(EntityResults.Entity::identifier).thenComparing(EntityResults.Entity::entityType);

    private static final Comparator<EntityResults.Label> LABEL_ORDER = Comparator
            .comparing(EntityResults.Label::value).thenComparing(EntityResults.Label::language)
            .thenComparing(EntityResults.Label::datatype);

    private final Supplier<OWLOntology> activeOntology;

    OntologyEntities(Supplier<OWLOntology> activeOntology) {
        this.activeOntology = Objects.requireNonNull(activeOntology, "Active ontology lookup must not be null");
    }

    EntityResults find(String query) throws AgentToolException {
        String match = requireText(query, "Provide a nonblank label or identifier query.").strip().toLowerCase(Locale.ROOT);
        var scope = scope();
        var entities = scope.root().getSignature(Imports.INCLUDED).stream()
                .map(entity -> describe(entity, scope.ontologies()))
                .filter(entity -> matches(entity, match))
                .sorted(ENTITY_ORDER).toList();
        return new EntityResults(entities);
    }

    EntityResults parents(String identifier) throws AgentToolException {
        return related(identifier, true);
    }

    EntityResults children(String identifier) throws AgentToolException {
        return related(identifier, false);
    }

    private EntityResults related(String identifier, boolean parents) throws AgentToolException {
        IRI iri = classIri(identifier);
        var scope = scope();
        if (!scope.root().containsClassInSignature(iri, Imports.INCLUDED)) {
            throw new AgentToolException(ErrorCode.NOT_FOUND, "The named class is not in the active ontology's import closure.");
        }
        var owlClass = scope.root().getOWLOntologyManager().getOWLDataFactory().getOWLClass(iri);
        var related = scope.ontologies().stream().flatMap(ontology ->
                        (parents ? ontology.getSubClassAxiomsForSubClass(owlClass)
                                : ontology.getSubClassAxiomsForSuperClass(owlClass)).stream())
                .filter(axiom -> !axiom.getSubClass().isAnonymous() && !axiom.getSuperClass().isAnonymous())
                .map(axiom -> parents ? axiom.getSuperClass().asOWLClass() : axiom.getSubClass().asOWLClass())
                .distinct().map(entity -> describe(entity, scope.ontologies())).sorted(ENTITY_ORDER).toList();
        return new EntityResults(related);
    }

    private Scope scope() throws AgentToolException {
        OWLOntology root = activeOntology.get(); // Resolve exactly once; do not retain a stale active ontology.
        if (root == null) {
            throw new AgentToolException(ErrorCode.UNAVAILABLE, "Open an active ontology before querying entities.");
        }
        Set<OWLOntology> ontologies = root.getImportsClosure();
        for (var ontology : ontologies) {
            for (var declaration : ontology.getImportsDeclarations()) {
                if (ontology.getOWLOntologyManager().getImportedOntology(declaration) == null) {
                    throw new AgentToolException(ErrorCode.UNAVAILABLE,
                            "A declared import is not loaded; load all imports before querying entities.");
                }
            }
        }
        return new Scope(root, List.copyOf(ontologies));
    }

    private EntityResults.Entity describe(OWLEntity entity, List<OWLOntology> ontologies) {
        var labels = ontologies.stream().flatMap(ontology -> ontology.getAnnotationAssertionAxioms(entity.getIRI()).stream())
                .filter(axiom -> axiom.getProperty().isLabel())
                .flatMap(axiom -> axiom.getValue().asLiteral().stream())
                .map(literal -> new EntityResults.Label(literal.getLiteral(), literal.getLang(),
                        literal.getDatatype().getIRI().toString()))
                .distinct().sorted(LABEL_ORDER).toList();
        return new EntityResults.Entity(entity.getIRI().toString(), labels, entity.getEntityType().getName());
    }

    private boolean matches(EntityResults.Entity entity, String match) {
        IRI iri = IRI.create(entity.identifier());
        return entity.identifier().toLowerCase(Locale.ROOT).contains(match)
                || iri.getShortForm().toLowerCase(Locale.ROOT).contains(match)
                || OboUtilities.getOboIdFromIri(iri).map(id -> id.toLowerCase(Locale.ROOT).contains(match)).orElse(false)
                || entity.labels().stream().anyMatch(label -> label.value().toLowerCase(Locale.ROOT).contains(match));
    }

    private IRI classIri(String identifier) throws AgentToolException {
        String value = requireText(identifier, "Provide an absolute class IRI.");
        try {
            URI uri = URI.create(value);
            if (!uri.isAbsolute()) throw new IllegalArgumentException();
            return IRI.create(uri);
        } catch (IllegalArgumentException e) {
            throw new AgentToolException(ErrorCode.INVALID_ARGUMENTS, "Provide an absolute class IRI.");
        }
    }

    private String requireText(String value, String message) throws AgentToolException {
        if (value == null || value.isBlank()) throw new AgentToolException(ErrorCode.INVALID_ARGUMENTS, message);
        return value;
    }

    private record Scope(OWLOntology root, List<OWLOntology> ontologies) {}
}
