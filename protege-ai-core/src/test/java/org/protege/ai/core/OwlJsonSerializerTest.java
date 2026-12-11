package org.protege.ai.core;

import jakarta.json.JsonObject;
import org.glassfish.json.JsonProviderImpl;
import org.junit.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.change.OWLOntologyChangeData;
import org.semanticweb.owlapi.change.OWLOntologyChangeDataVisitor;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.vocab.OWLFacet;

import java.io.StringReader;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class OwlJsonSerializerTest {
    private final OwlJsonSerializer serializer = new OwlJsonSerializer();

    private JsonObject parse(String json) {
        try (var reader = new JsonProviderImpl().createReader(new StringReader(json))) {
            var document = reader.readObject();
            assertEquals(1, document.getInt("formatVersion"));
            return document.getJsonObject("value");
        }
    }

    private Set<Class<?>> dispatches(Class<?> visitor) {
        return Arrays.stream(visitor.getMethods()).filter(m -> m.getName().equals("visit") && m.getParameterCount() == 1)
                .map(m -> m.getParameterTypes()[0]).collect(Collectors.toSet());
    }

    private List<OWLObject> samples() throws Exception {
        var f = OWLManager.getOWLDataFactory();
        var i = IRI.create("urn:test:a");
        var j = IRI.create("urn:test:b");
        var a = f.getOWLClass(i);
        var b = f.getOWLClass(j);
        var p = f.getOWLObjectProperty(IRI.create("urn:test:p"));
        var q = f.getOWLObjectProperty(IRI.create("urn:test:q"));
        var d = f.getOWLDataProperty(IRI.create("urn:test:d"));
        var e = f.getOWLDataProperty(IRI.create("urn:test:e"));
        var ap = f.getOWLAnnotationProperty(IRI.create("urn:test:ap"));
        var aq = f.getOWLAnnotationProperty(IRI.create("urn:test:aq"));
        var n = f.getOWLNamedIndividual(IRI.create("urn:test:n"));
        var m = f.getOWLNamedIndividual(IRI.create("urn:test:m"));
        var datatype = f.getIntegerOWLDatatype();
        var otherDatatype = f.getOWLDatatype(IRI.create("urn:test:datatype"));
        var literal = f.getOWLLiteral("Pizza", "en");
        var facet = f.getOWLFacetRestriction(OWLFacet.MIN_INCLUSIVE, f.getOWLLiteral(1));
        var annotation = f.getOWLAnnotation(ap, literal);
        var variable = f.getSWRLVariable(i);
        var secondVariable = f.getSWRLVariable(j);
        var literalArgument = f.getSWRLLiteralArgument(literal);
        var classAtom = f.getSWRLClassAtom(a, variable);
        var propertyAtom = f.getSWRLObjectPropertyAtom(p, variable, secondVariable);
        return List.of(
                i, a, p, d, ap, n, datatype, f.getOWLAnonymousIndividual("test-anonymous"), literal, annotation,
                f.getOWLObjectInverseOf(p),
                f.getOWLObjectIntersectionOf(a, b), f.getOWLObjectUnionOf(a, b), f.getOWLObjectComplementOf(a),
                f.getOWLObjectSomeValuesFrom(p, a), f.getOWLObjectAllValuesFrom(p, a), f.getOWLObjectHasValue(p, n),
                f.getOWLObjectMinCardinality(1, p, a), f.getOWLObjectExactCardinality(2, p, a), f.getOWLObjectMaxCardinality(3, p, a),
                f.getOWLObjectHasSelf(p), f.getOWLObjectOneOf(n, m),
                f.getOWLDataSomeValuesFrom(d, datatype), f.getOWLDataAllValuesFrom(d, datatype), f.getOWLDataHasValue(d, literal),
                f.getOWLDataMinCardinality(1, d, datatype), f.getOWLDataExactCardinality(2, d, datatype), f.getOWLDataMaxCardinality(3, d, datatype),
                f.getOWLDataIntersectionOf(datatype, otherDatatype), f.getOWLDataUnionOf(datatype, otherDatatype),
                f.getOWLDataComplementOf(datatype), f.getOWLDataOneOf(literal), f.getOWLDatatypeRestriction(datatype, facet), facet,
                f.getOWLDeclarationAxiom(a), f.getOWLSubClassOfAxiom(a, b), f.getOWLEquivalentClassesAxiom(a, b),
                f.getOWLDisjointClassesAxiom(a, b), f.getOWLDisjointUnionAxiom(a, Set.of(a, b)),
                f.getOWLClassAssertionAxiom(a, n), f.getOWLSameIndividualAxiom(n, m), f.getOWLDifferentIndividualsAxiom(n, m),
                f.getOWLObjectPropertyAssertionAxiom(p, n, m), f.getOWLNegativeObjectPropertyAssertionAxiom(p, n, m),
                f.getOWLDataPropertyAssertionAxiom(d, n, literal), f.getOWLNegativeDataPropertyAssertionAxiom(d, n, literal),
                f.getOWLSubObjectPropertyOfAxiom(p, q), f.getOWLSubDataPropertyOfAxiom(d, e), f.getOWLSubPropertyChainOfAxiom(List.of(q, p), p),
                f.getOWLEquivalentObjectPropertiesAxiom(p, q), f.getOWLDisjointObjectPropertiesAxiom(p, q),
                f.getOWLEquivalentDataPropertiesAxiom(d, e), f.getOWLDisjointDataPropertiesAxiom(d, e), f.getOWLInverseObjectPropertiesAxiom(p, q),
                f.getOWLObjectPropertyDomainAxiom(p, a), f.getOWLObjectPropertyRangeAxiom(p, b),
                f.getOWLDataPropertyDomainAxiom(d, a), f.getOWLDataPropertyRangeAxiom(d, datatype),
                f.getOWLFunctionalObjectPropertyAxiom(p), f.getOWLInverseFunctionalObjectPropertyAxiom(p),
                f.getOWLReflexiveObjectPropertyAxiom(p), f.getOWLIrreflexiveObjectPropertyAxiom(p), f.getOWLSymmetricObjectPropertyAxiom(p),
                f.getOWLAsymmetricObjectPropertyAxiom(p), f.getOWLTransitiveObjectPropertyAxiom(p), f.getOWLFunctionalDataPropertyAxiom(d),
                f.getOWLHasKeyAxiom(a, List.of(p, d)), f.getOWLDatatypeDefinitionAxiom(otherDatatype, datatype),
                f.getOWLAnnotationAssertionAxiom(ap, i, literal), f.getOWLSubAnnotationPropertyOfAxiom(ap, aq),
                f.getOWLAnnotationPropertyDomainAxiom(ap, i), f.getOWLAnnotationPropertyRangeAxiom(ap, j),
                f.getSWRLRule(Set.of(classAtom), Set.of(propertyAtom)), classAtom, f.getSWRLDataRangeAtom(datatype, variable), propertyAtom,
                f.getSWRLDataPropertyAtom(d, variable, secondVariable), f.getSWRLBuiltInAtom(i, List.of(secondVariable, literalArgument)),
                f.getSWRLSameIndividualAtom(variable, secondVariable), f.getSWRLDifferentIndividualsAtom(variable, secondVariable),
                variable, f.getSWRLIndividualArgument(n), literalArgument,
                OWLManager.createOWLOntologyManager().createOntology(IRI.create("urn:test:ontology")));
    }

    @Test
    public void everyInstalledObjectVisitorDispatchHasAnExplicitHandlerAndWorkingSample() throws Exception {
        var expected = dispatches(OWLObjectVisitorEx.class);
        assertEquals(84, expected.size());
        var seen = new HashSet<Class<?>>();
        for (var sample : samples()) {
            var matching = expected.stream().filter(t -> t.isInstance(sample)).toList();
            assertEquals(sample.getClass().getName(), 1, matching.size());
            var type = matching.getFirst();
            seen.add(type);
            assertEquals(type.getSimpleName(), parse(serializer.serialize(sample)).getString("type"));
        }
        assertEquals(expected, seen);
        var all = new HashSet<>(expected);
        all.addAll(dispatches(OWLOntologyChangeVisitorEx.class));
        all.addAll(dispatches(OWLOntologyChangeDataVisitor.class));
        var encoder = Class.forName(OwlJsonSerializer.class.getName() + "$Encoder");
        var implemented = Arrays.stream(encoder.getDeclaredMethods()).filter(m -> m.getName().equals("visit") && !m.isBridge())
                .map(m -> m.getParameterTypes()[0]).collect(Collectors.toSet());
        assertEquals(98, all.size());
        assertEquals(all, implemented);
    }

    @Test
    public void changesDataAndRecordsAreStructuredWithoutApplyingThem() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology(IRI.create("urn:test:old"));
        var f = manager.getOWLDataFactory();
        var axiom = f.getOWLDeclarationAxiom(f.getOWLClass(IRI.create("urn:test:a")));
        var imported = f.getOWLImportsDeclaration(IRI.create("urn:test:import"));
        var annotation = f.getOWLAnnotation(f.getRDFSLabel(), f.getOWLLiteral("Pizza"));
        var oldId = ontology.getOntologyID();
        List<OWLOntologyChange> changes = List.of(new AddAxiom(ontology, axiom), new RemoveAxiom(ontology, axiom),
                new AddImport(ontology, imported), new RemoveImport(ontology, imported),
                new AddOntologyAnnotation(ontology, annotation), new RemoveOntologyAnnotation(ontology, annotation),
                new SetOntologyID(ontology, new OWLOntologyID(IRI.create("urn:test:new"))));
        for (var change : changes) {
            var node = parse(serializer.serialize(change));
            assertEquals(change.getClass().getSimpleName(), node.getString("type"));
            assertEquals("urn:test:old", node.getJsonObject("targetOntology").getString("ontologyIri"));
            var data = parse(serializer.serialize(change.getChangeData()));
            assertEquals(change.getChangeData().getClass().getSimpleName(), data.getString("type"));
            assertFalse(data.containsKey("targetOntology"));
            var record = parse(serializer.serialize(change.getChangeRecord()));
            assertEquals("OWLOntologyChangeRecord", record.getString("type"));
            assertEquals(data, record.getJsonObject("data"));
        }
        var renamed = parse(serializer.serialize(changes.getLast()));
        assertEquals("urn:test:old", renamed.getJsonObject("originalOntologyId").getString("ontologyIri"));
        assertEquals("urn:test:new", renamed.getJsonObject("data").getJsonObject("newOntologyId").getString("ontologyIri"));
        assertEquals(oldId, ontology.getOntologyID());
        assertEquals(0, ontology.getAxiomCount());
        assertTrue(ontology.getImportsDeclarations().isEmpty());
        assertTrue(ontology.getAnnotations().isEmpty());
        assertEquals("urn:test:import", parse(serializer.serialize(imported)).getString("iri"));
    }

    @Test
    public void preservesLiteralLexicalFormsEscapingPunningAndNestedAnnotations() {
        var f = OWLManager.getOWLDataFactory();
        var literal = f.getOWLLiteral("line\n\"quoted\" \\ emoji 😀", "en");
        var node = parse(serializer.serialize(literal));
        assertEquals(literal.getLiteral(), node.getString("lexicalForm"));
        assertEquals("en", node.getString("language"));
        assertEquals(literal.getDatatype().getIRI().toString(), node.getString("datatypeIri"));
        var iri = IRI.create("urn:test:punned");
        assertNotEquals(parse(serializer.serialize(f.getOWLClass(iri))), parse(serializer.serialize(f.getOWLNamedIndividual(iri))));
        var inner = f.getOWLAnnotation(f.getRDFSComment(), literal);
        var annotation = f.getOWLAnnotation(f.getRDFSLabel(), literal, Set.of(inner));
        var axiom = f.getOWLDeclarationAxiom(f.getOWLClass(iri), Set.of(annotation));
        var encoded = parse(serializer.serialize(axiom));
        assertEquals("OWLAnnotation", encoded.getJsonArray("annotations").getJsonObject(0).getJsonArray("annotations")
                .getJsonObject(0).getString("type"));
    }

    @Test
    public void ontologySnapshotsStayLocalEvenWithCyclicImports() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var a = manager.createOntology(IRI.create("urn:test:ontology:a"));
        var b = manager.createOntology(IRI.create("urn:test:ontology:b"));
        var f = manager.getOWLDataFactory();
        manager.applyChange(new AddImport(a, f.getOWLImportsDeclaration(b.getOntologyID().getOntologyIRI().orElseThrow())));
        manager.applyChange(new AddImport(b, f.getOWLImportsDeclaration(a.getOntologyID().getOntologyIRI().orElseThrow())));
        manager.addAxiom(a, f.getOWLDeclarationAxiom(f.getOWLClass(IRI.create("urn:test:local"))));
        manager.addAxiom(b, f.getOWLDeclarationAxiom(f.getOWLClass(IRI.create("urn:test:imported"))));
        var node = parse(serializer.serialize(a));
        assertEquals(1, node.getJsonArray("axioms").size());
        assertEquals("urn:test:local", node.getJsonArray("axioms").getJsonObject(0).getJsonObject("entity").getString("iri"));
        assertEquals("urn:test:ontology:b", node.getJsonArray("imports").getJsonObject(0).getString("iri"));
        assertEquals(1, a.getAxiomCount());
        assertEquals(1, b.getAxiomCount());
        var anonymous = parse(serializer.serialize(manager.createOntology())).getJsonObject("id");
        assertTrue(anonymous.containsKey("anonymousId"));
        assertFalse(anonymous.containsKey("ontologyIri"));
    }

    @Test
    public void preservesOrderedChainsAndArgumentsButSortsSets() {
        var f = OWLManager.getOWLDataFactory();
        var p = f.getOWLObjectProperty(IRI.create("urn:test:p"));
        var q = f.getOWLObjectProperty(IRI.create("urn:test:q"));
        var chain = parse(serializer.serialize(f.getOWLSubPropertyChainOfAxiom(List.of(q, p), p))).getJsonArray("chain");
        assertEquals("urn:test:q", chain.getJsonObject(0).getString("iri"));
        assertEquals("urn:test:p", chain.getJsonObject(1).getString("iri"));
        var first = f.getSWRLVariable(IRI.create("urn:test:z"));
        var second = f.getSWRLVariable(IRI.create("urn:test:a"));
        var arguments = parse(serializer.serialize(f.getSWRLBuiltInAtom(IRI.create("urn:test:fn"), List.of(first, second)))).getJsonArray("arguments");
        assertEquals("urn:test:z", arguments.getJsonObject(0).getString("iri"));
        var a = f.getOWLClass(IRI.create("urn:test:a"));
        var b = f.getOWLClass(IRI.create("urn:test:b"));
        assertEquals(serializer.serialize(f.getOWLObjectIntersectionOf(a, b)), serializer.serialize(f.getOWLObjectIntersectionOf(b, a)));
        assertEquals(serializer.serialize(f.getOWLInverseObjectPropertiesAxiom(p, q)), serializer.serialize(f.getOWLInverseObjectPropertiesAxiom(q, p)));
    }

    @Test
    public void standaloneSerializerClassesLoadWithJacksonExplicitlyDenied() throws Exception {
        var parent = getClass().getClassLoader();
        String prefix = OwlJsonSerializer.class.getName();
        var isolated = new ClassLoader(parent) {
            @Override
            protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("com.fasterxml.jackson.")) throw new ClassNotFoundException("Jackson denied");
                if (!name.equals(prefix) && !name.startsWith(prefix + "$")) return super.loadClass(name, resolve);
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    try (var bytes = parent.getResourceAsStream(name.replace('.', '/') + ".class")) {
                        if (bytes == null) throw new ClassNotFoundException(name);
                        byte[] code = bytes.readAllBytes();
                        loaded = defineClass(name, code, 0, code.length);
                    } catch (java.io.IOException e) { throw new ClassNotFoundException(name, e); }
                }
                if (resolve) resolveClass(loaded);
                return loaded;
            }
        };
        var type = Class.forName(prefix, true, isolated);
        var instance = type.getConstructor().newInstance();
        var value = OWLManager.getOWLDataFactory().getOWLClass(IRI.create("urn:test:no-jackson"));
        String encoded = (String) type.getMethod("serialize", OWLObject.class).invoke(instance, value);
        assertEquals("OWLClass", parse(encoded).getString("type"));
    }

    @Test
    public void rejectsUnknownDispatchNullsAndOversizeValuesWithoutPartialResults() {
        assertThrows(IllegalArgumentException.class, () -> serializer.serialize(mock(OWLObject.class)));
        assertThrows(IllegalArgumentException.class, () -> serializer.serialize(mock(OWLOntologyChange.class)));
        assertThrows(IllegalArgumentException.class, () -> serializer.serialize(mock(OWLOntologyChangeData.class)));
        assertThrows(NullPointerException.class, () -> serializer.serialize((OWLObject) null));
        assertThrows(IllegalArgumentException.class, () -> new OwlJsonSerializer(0, 10));
        var f = OWLManager.getOWLDataFactory();
        var a = f.getOWLClass(IRI.create("urn:test:a"));
        assertThrows(IllegalArgumentException.class, () -> new OwlJsonSerializer(1, 100).serialize(a));
        assertThrows(IllegalArgumentException.class, () -> new OwlJsonSerializer(100, 1).serialize(a));
    }
}
