package org.protege.ai.core.query;

import org.protege.ai.api.AgentToolException;
import org.semanticweb.owlapi.functional.renderer.FunctionalSyntaxObjectRenderer;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.util.DefaultPrefixManager;

import java.io.StringWriter;
import java.util.Comparator;
import java.util.stream.Stream;

import static org.protege.ai.core.query.QueryResults.*;

/** Converts OWL values into small results without relying on UI rendering preferences. */
final class QuerySupport {
    static final Comparator<Axiom> AXIOM_ORDER = Comparator.comparing(Axiom::functionalSyntax)
            .thenComparing(Axiom::source, QueryContext.SOURCE_ORDER);
    private static final Comparator<String> TEXT = Comparator.nullsFirst(Comparator.naturalOrder());
    static final Comparator<Annotation> ANNOTATION_ORDER = Comparator.comparing(Annotation::propertyIri)
            .thenComparing(a -> a.value().kind()).thenComparing(a -> a.value().value())
            .thenComparing(a -> a.value().language(), TEXT).thenComparing(a -> a.value().datatypeIri(), TEXT)
            .thenComparing(Annotation::source, QueryContext.SOURCE_ORDER);
    static final Comparator<Fact> FACT_ORDER = Comparator.comparing(Fact::relation)
            .thenComparing(Fact::propertyIri, TEXT).thenComparing(Fact::inverseProperty)
            .thenComparing(f -> f.expression() == null ? null : f.expression().functionalSyntax(), TEXT)
            .thenComparing(f -> f.value() == null ? null : f.value().kind().name(), TEXT)
            .thenComparing(f -> f.value() == null ? null : f.value().value(), TEXT)
            .thenComparing(f -> f.value() == null ? null : f.value().datatypeIri(), TEXT)
            .thenComparing(f -> f.value() == null ? null : f.value().language(), TEXT)
            .thenComparing(Fact::axiom, AXIOM_ORDER);

    private QuerySupport() {
    }

    static void requireClass(OWLClass owlClass) throws AgentToolException {
        QueryContext.iri(owlClass == null ? null : owlClass.getIRI().toString(), "/classIri");
    }

    static String render(OWLObject object) {
        var writer = new StringWriter();
        var renderer = new FunctionalSyntaxObjectRenderer(null, writer);
        var prefixes = new DefaultPrefixManager();
        prefixes.clear();
        renderer.setPrefixManager(prefixes);
        object.accept(renderer);
        return writer.toString();
    }

    static Axiom axiom(OWLAxiom axiom, OWLOntology ontology) {
        return new Axiom(axiom.getAxiomType().getName(), render(axiom), QueryContext.source(ontology));
    }

    static Expression expression(OWLObject object) {
        String iri = object instanceof OWLEntity entity ? entity.getIRI().toString()
                : object instanceof IRI value ? value.toString() : null;
        String type = object instanceof OWLClassExpression ce ? ce.getClassExpressionType().getName()
                : object instanceof OWLDataRange range ? range.getDataRangeType().name()
                : object instanceof OWLPropertyExpression ? "Property" : "IRI";
        return new Expression(type, iri, render(object));
    }

    static AnnotationValue value(OWLObject value) {
        if (value instanceof OWLLiteral literal) {
            return new AnnotationValue(ValueKind.LITERAL, literal.getLiteral(),
                    literal.getDatatype().getIRI().toString(), literal.getLang());
        }
        if (value instanceof OWLNamedIndividual individual) {
            return new AnnotationValue(ValueKind.IRI, individual.getIRI().toString(), null, null);
        }
        if (value instanceof IRI iri) {
            return new AnnotationValue(ValueKind.IRI, iri.toString(), null, null);
        }
        return new AnnotationValue(ValueKind.ANONYMOUS, ((OWLAnonymousIndividual) value).getID().getID(), null, null);
    }

    static String propertyIri(OWLPropertyExpression property) {
        return property instanceof OWLObjectPropertyExpression object
                ? object.getNamedProperty().getIRI().toString()
                : ((OWLEntity) property).getIRI().toString();
    }

    static boolean inverse(OWLPropertyExpression property) {
        return property instanceof OWLObjectPropertyExpression object && object.isAnonymous();
    }

    static Stream<OWLAxiom> references(OWLOntology ontology, IRI iri) {
        return Stream.concat(ontology.getEntitiesInSignature(iri).stream()
                .flatMap(e -> ontology.getReferencingAxioms(e).stream()),
                ontology.getReferencingAxioms(iri).stream()).distinct();
    }
}
