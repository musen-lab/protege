package org.protege.editor.owl.model.io.jsonld;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.jsonldjava.core.JsonLdConsts;
import com.github.jsonldjava.core.JsonLdOptions;
import com.github.jsonldjava.core.JsonLdProcessor;
import org.junit.Before;
import org.junit.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.formats.RDFJsonLDDocumentFormat;
import org.semanticweb.owlapi.io.StreamDocumentTarget;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.io.StringDocumentTarget;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.rio.RioJsonLDStorerFactory;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class ConfigurableJsonLdStorerTest {

    private static final String NS = "http://example.org/zoo#";

    private static final String OTHER_NS = "http://other.org/ns#";

    private final ObjectMapper mapper = new ObjectMapper();

    private OWLOntologyManager manager;

    private OWLDataFactory df;

    private OWLOntology ontology;

    private JsonLdPreferences prefs;

    @Before
    public void setUp() throws Exception {
        manager = OWLManager.createOWLOntologyManager();
        df = manager.getOWLDataFactory();
        ontology = manager.createOntology(IRI.create("http://example.org/zoo"));

        OWLClass cat = df.getOWLClass(IRI.create(NS + "Cat"));
        OWLClass animal = df.getOWLClass(IRI.create(NS + "Animal"));
        OWLClass dog = df.getOWLClass(IRI.create(NS + "Dog"));
        OWLObjectProperty eats = df.getOWLObjectProperty(IRI.create(NS + "eats"));
        OWLDataProperty age = df.getOWLDataProperty(IRI.create(NS + "age"));
        // Local name "ex" is the same as a prefix name below
        OWLObjectProperty ex = df.getOWLObjectProperty(IRI.create(OTHER_NS + "ex"));
        OWLNamedIndividual tom = df.getOWLNamedIndividual(IRI.create(NS + "tom"));

        manager.addAxiom(ontology, df.getOWLDeclarationAxiom(cat));
        manager.addAxiom(ontology, df.getOWLDeclarationAxiom(eats));
        manager.addAxiom(ontology, df.getOWLDeclarationAxiom(age));
        manager.addAxiom(ontology, df.getOWLDeclarationAxiom(ex));
        manager.addAxiom(ontology, df.getOWLSubClassOfAxiom(cat,
                df.getOWLObjectSomeValuesFrom(eats, df.getOWLObjectUnionOf(animal, dog))));
        manager.addAxiom(ontology, df.getOWLClassAssertionAxiom(cat, tom));
        manager.addAxiom(ontology, df.getOWLObjectPropertyAssertionAxiom(eats, tom, tom));
        manager.addAxiom(ontology, df.getOWLObjectPropertyAssertionAxiom(ex, tom, tom));
        manager.addAxiom(ontology, df.getOWLDataPropertyAssertionAxiom(age, tom, df.getOWLLiteral(30)));
        addAnnotation(cat, df.getRDFSLabel(), df.getOWLLiteral("Cat", "en"));
        addAnnotation(cat, df.getRDFSLabel(), df.getOWLLiteral("Chat", "fr"));
        addAnnotation(cat, df.getRDFSComment(), df.getOWLLiteral("A cat", "en"));
        addAnnotation(cat, df.getRDFSComment(), df.getOWLLiteral("Feline", "en"));

        prefs = new JsonLdPreferences(InMemoryPreferences::new);
    }

    private void addAnnotation(OWLEntity subject, OWLAnnotationProperty property, OWLLiteral value) {
        manager.addAxiom(ontology, df.getOWLAnnotationAssertionAxiom(subject.getIRI(), df.getOWLAnnotation(property, value)));
    }

    private ConfigurableJsonLDDocumentFormat formatWithPrefixes() {
        ConfigurableJsonLDDocumentFormat format = new ConfigurableJsonLDDocumentFormat();
        format.setPrefix("ex:", NS);
        format.setPrefix("rdfs:", "http://www.w3.org/2000/01/rdf-schema#");
        format.setPrefix("owl:", "http://www.w3.org/2002/07/owl#");
        return format;
    }

    private String save(OWLOntology ont, OWLDocumentFormat format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new ConfigurableJsonLdStorer(prefs).storeOntology(ont, new StreamDocumentTarget(out), format);
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static OWLOntology reload(String jsonLd) throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        // Don't try to download the imported ontology from the imports test
        m.setOntologyLoaderConfiguration(m.getOntologyLoaderConfiguration()
                .addIgnoredImport(IRI.create("http://example.org/imported")));
        return m.loadOntologyFromOntologyDocument(
                new StringDocumentSource(jsonLd, IRI.create("http://example.org/doc"), new RDFJsonLDDocumentFormat(), null));
    }

    private static Set<OWLAxiom> content(OWLOntology ont) {
        Set<OWLAxiom> axioms = new HashSet<>(ont.getLogicalAxioms());
        axioms.addAll(ont.getAxioms(AxiomType.ANNOTATION_ASSERTION));
        return axioms;
    }

    @Test
    public void everyPresetSavesAndReopensWithNothingLost() throws Exception {
        for (JsonLdPreset preset : JsonLdPreset.values()) {
            if (preset == JsonLdPreset.CUSTOM) {
                continue;
            }
            prefs.applyPreset(preset);
            OWLOntology reloaded = reload(save(ontology, formatWithPrefixes()));
            assertEquals("Content differs after save and reopen with preset " + preset, content(ontology), content(reloaded));
        }
    }

    @Test
    public void webFriendlyUsesPrefixesAndShortNames() throws Exception {
        JsonNode root = mapper.readTree(save(ontology, formatWithPrefixes()));

        JsonNode context = root.get("@context");
        assertNotNull("Root should have @context", context);
        assertEquals(NS, context.get("ex").asText());
        assertEquals("@id", context.get("eats").get("@type").asText());
        assertTrue("Body should use the short name 'eats'", root.toString().contains("\"eats\""));
        assertFalse("Body should not use the long form of eats", root.toString().contains("\"ex:eats\":"));
    }

    @Test
    public void aShortNameNeverReplacesAPrefix() throws Exception {
        JsonNode context = mapper.readTree(save(ontology, formatWithPrefixes())).get("@context");
        assertEquals("The ex prefix must stay the prefix", NS, context.get("ex").asText());
    }

    @Test
    public void languageMapsKeepEveryValue() throws Exception {
        String out = save(ontology, formatWithPrefixes());
        JsonNode cat = findNode(mapper.readTree(out), "ex:Cat");
        assertNotNull(cat);
        JsonNode comments = cat.get("comment").get("en");
        assertTrue("Both English comments should be kept", comments.isArray() && comments.size() == 2);
        assertEquals("Chat", cat.get("label").get("fr").asText());
    }

    @Test
    public void noVocabUnlessTurnedOn() throws Exception {
        ConfigurableJsonLDDocumentFormat format = formatWithPrefixes();
        format.setDefaultPrefix(NS);
        assertFalse(mapper.readTree(save(ontology, format)).get("@context").has("@vocab"));

        prefs.setUseVocab(true);
        assertEquals(NS, mapper.readTree(save(ontology, format)).get("@context").get("@vocab").asText());
    }

    @Test
    public void vocabUsesTheConfiguredPrefixInsteadOfTheOntologyIri() throws Exception {
        prefs.setUseVocab(true);
        ConfigurableJsonLDDocumentFormat format = formatWithPrefixes();
        String namespace = "http://example.org/different/";
        format.setDefaultPrefix(namespace);
        JsonNode context = mapper.readTree(save(ontology, format)).path("@context");
        assertEquals(namespace, context.path("@vocab").asText());
        assertEquals(namespace, context.path("@base").asText());
    }

    @Test
    public void noVocabOrBaseIsGuessedWithoutADefaultPrefix() throws Exception {
        prefs.setUseVocab(true);
        for (OWLDocumentFormat format : new OWLDocumentFormat[]{formatWithPrefixes(), new RDFJsonLDDocumentFormat()}) {
            JsonNode context = mapper.readTree(save(ontology, format)).path("@context");
            assertFalse(context.has("@vocab"));
            assertFalse(context.has("@base"));
        }
    }

    @Test
    public void opaqueDefaultPrefixesSupplyVocabWithoutARelativeBase() throws Exception {
        prefs.setUseVocab(true);
        ConfigurableJsonLDDocumentFormat format = formatWithPrefixes();
        format.setDefaultPrefix("urn:example:");
        JsonNode context = mapper.readTree(save(ontology, format)).path("@context");
        assertEquals("urn:example:", context.path("@vocab").asText());
        assertFalse(context.has("@base"));
        assertEquals(content(ontology), content(reload(save(ontology, format))));
    }

    @Test
    public void contextComesFirst() throws Exception {
        prefs.setKeyOrdering(KeyOrdering.NONE);
        String out = save(ontology, formatWithPrefixes());
        assertEquals("@context", mapper.readTree(out).fieldNames().next());
    }

    @Test
    public void expandedIsAnArrayWithoutContext() throws Exception {
        prefs.applyPreset(JsonLdPreset.EXPANDED);
        JsonNode root = mapper.readTree(save(ontology, formatWithPrefixes()));
        assertTrue(root.isArray());
        assertFalse(root.toString().contains("@context"));
    }

    @Test
    public void flattenedHasContextAndGraph() throws Exception {
        prefs.setDocumentForm(DocumentForm.FLATTENED);
        JsonNode root = mapper.readTree(save(ontology, formatWithPrefixes()));
        assertTrue(root.has("@context"));
        assertTrue(root.get("@graph").isArray());
    }

    @Test
    public void nativeNumbersFollowTheSetting() throws Exception {
        assertTrue(findNode(mapper.readTree(save(ontology, formatWithPrefixes())), "ex:tom").get("age").isNumber());
        prefs.setUseNativeTypes(false);
        assertFalse(findNode(mapper.readTree(save(ontology, formatWithPrefixes())), "ex:tom").get("age").isNumber());
    }

    @Test
    public void savesKeepImportDeclarationsWithoutMergingImportedAxioms() throws Exception {
        OWLOntology imported = manager.createOntology(IRI.create("http://example.org/imported"));
        OWLClass bird = df.getOWLClass(IRI.create(NS + "Bird"));
        OWLClass animal = df.getOWLClass(IRI.create(NS + "Animal"));
        manager.addAxiom(imported, df.getOWLSubClassOfAxiom(bird, animal));
        manager.applyChange(new AddImport(ontology, df.getOWLImportsDeclaration(imported.getOntologyID().getOntologyIRI().get())));
        OWLAxiom importedAxiom = df.getOWLSubClassOfAxiom(bird, animal);

        // A preference saved by an earlier build must no longer enable merging.
        InMemoryPreferences store = new InMemoryPreferences();
        store.putBoolean("includeImportsClosure", true);
        prefs = new JsonLdPreferences(() -> store);
        for (JsonLdPreset preset : JsonLdPreset.values()) {
            prefs.applyPreset(preset);
            OWLOntology reopened = reload(save(ontology, formatWithPrefixes()));
            assertEquals("Import declarations must survive " + preset,
                    ontology.getImportsDeclarations(), reopened.getImportsDeclarations());
            assertFalse("Imported axioms must stay in their own ontology for " + preset,
                    reopened.containsAxiom(importedAxiom));
            assertEquals("Local content must survive " + preset, content(ontology), content(reopened));
        }
    }

    @Test
    public void directRenderingMatchesThePreviousDraftPipeline() throws Exception {
        OWLClass cat = df.getOWLClass(IRI.create(NS + "Cat"));
        manager.addAxiom(ontology, df.getOWLSubClassOfAxiom(cat, df.getOWLThing(),
                java.util.Collections.singleton(df.getOWLAnnotation(df.getRDFSComment(),
                        df.getOWLLiteral("annotated axiom")))));
        addAnnotation(cat, df.getRDFSComment(), df.getOWLLiteral("é\n\"quoted\""));
        addAnnotation(cat, df.getRDFSComment(), df.getOWLLiteral("01", df.getIntegerOWLDatatype()));
        OWLAnonymousIndividual a = df.getOWLAnonymousIndividual("a");
        OWLAnonymousIndividual b = df.getOWLAnonymousIndividual("b");
        manager.addAxiom(ontology, df.getOWLAnnotationAssertionAxiom(df.getRDFSSeeAlso(), cat.getIRI(), a));
        manager.addAxiom(ontology, df.getOWLAnnotationAssertionAxiom(df.getRDFSSeeAlso(), a, b));
        manager.addAxiom(ontology, df.getOWLAnnotationAssertionAxiom(df.getRDFSSeeAlso(), b, a));
        manager.applyChange(new AddOntologyAnnotation(ontology,
                df.getOWLAnnotation(df.getRDFSLabel(), df.getOWLLiteral("Ontology", "en"))));
        manager.applyChange(new AddImport(ontology,
                df.getOWLImportsDeclaration(IRI.create("http://example.org/imported"))));
        JsonLdOptions canonical = new JsonLdOptions();
        canonical.format = JsonLdConsts.APPLICATION_NQUADS;
        for (boolean missingTypes : new boolean[]{false, true}) {
            RDFJsonLDDocumentFormat format = new RDFJsonLDDocumentFormat();
            format.setAddMissingTypes(missingTypes);
            ByteArrayOutputStream draft = new ByteArrayOutputStream();
            new RioJsonLDStorerFactory().createStorer().storeOntology(ontology, new StreamDocumentTarget(draft), format);
            for (boolean nativeTypes : new boolean[]{false, true}) {
                for (boolean rdfType : new boolean[]{false, true}) {
                    prefs.setUseNativeTypes(nativeTypes);
                    prefs.setUseRdfType(rdfType);
                    Object expected = JsonLdPostProcessor.rebuild(new ByteArrayInputStream(draft.toByteArray()), prefs);
                    Object actual = JsonLdPostProcessor.fromDataset(JsonLdDatasetBuilder.build(ontology, format), prefs);
                    assertEquals(JsonLdProcessor.normalize(expected, canonical), JsonLdProcessor.normalize(actual, canonical));
                }
            }
        }
    }

    @Test
    public void collidingStatementHashesDoNotBreakDefaultGraphDeduplication() throws Exception {
        // Java's Aa/BB strings share a hash; enough combinations treeify a HashMap bucket.
        for (int i = 0; i < 32; i++) {
            StringBuilder id = new StringBuilder(NS);
            for (int bit = 0; bit < 5; bit++) {
                id.append((i & (1 << bit)) == 0 ? "Aa" : "BB");
            }
            manager.addAxiom(ontology, df.getOWLAnnotationAssertionAxiom(df.getRDFSComment(),
                    IRI.create(id.toString()), df.getOWLLiteral("collision")));
        }
        long count = JsonLdDatasetBuilder.build(ontology, formatWithPrefixes()).getQuads("@default").stream()
                .filter(quad -> "collision".equals(quad.getObject().getValue())).count();
        assertEquals(32, count);
    }

    @Test
    public void directRenderingHonorsCancellation() throws Exception {
        Thread.currentThread().interrupt();
        try {
            JsonLdDatasetBuilder.build(ontology, formatWithPrefixes());
            fail("Rendering must honor interruption");
        } catch (InterruptedIOException expected) {
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    public void termCollisionsStillStopSaving() throws Exception {
        prefs.setTermCollisionPolicy(TermCollisionPolicy.ERROR);
        manager.addAxiom(ontology, df.getOWLDeclarationAxiom(
                df.getOWLDataProperty(IRI.create(OTHER_NS + "age"))));
        try {
            save(ontology, formatWithPrefixes());
            fail("The short-name collision should stop the save");
        } catch (OWLOntologyStorageException expected) {
            assertTrue(expected.getMessage().contains("age"));
        }
    }

    @Test
    public void doesNotCloseTheCallersStream() throws Exception {
        boolean[] closed = {false};
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override
            public void close() {
                closed[0] = true;
            }
        };
        new ConfigurableJsonLdStorer(prefs).storeOntology(ontology, new StreamDocumentTarget(out), formatWithPrefixes());
        assertFalse(closed[0]);
        assertTrue(out.size() > 0);
    }

    @Test
    public void writerTargetWorks() throws Exception {
        StringDocumentTarget target = new StringDocumentTarget();
        new ConfigurableJsonLdStorer(prefs).storeOntology(ontology, target, formatWithPrefixes());
        assertTrue(mapper.readTree(target.toString()).has("@context"));
    }

    @Test
    public void storesPlainJsonLdFormatToo() throws Exception {
        assertTrue(new ConfigurableJsonLdStorer(prefs).canStoreOntology(new RDFJsonLDDocumentFormat()));
        assertEquals(content(ontology), content(reload(save(ontology, new RDFJsonLDDocumentFormat()))));
    }

    @Test
    public void preservesAddMissingTypesWithoutRecreatingSuppressedDeclarations() throws Exception {
        OWLOntology undeclared = manager.createOntology(IRI.create("http://example.org/undeclared"));
        OWLDataProperty property = df.getOWLDataProperty(IRI.create(NS + "undeclaredProperty"));
        OWLNamedIndividual individual = df.getOWLNamedIndividual(IRI.create(NS + "individual"));
        OWLAxiom assertion = df.getOWLDataPropertyAssertionAxiom(property, individual, df.getOWLLiteral("value"));
        OWLAxiom declaration = df.getOWLDeclarationAxiom(property);
        manager.addAxiom(undeclared, assertion);

        for (OWLDocumentFormat format : new OWLDocumentFormat[]{
                new ConfigurableJsonLDDocumentFormat(), new RDFJsonLDDocumentFormat()}) {
            for (boolean addMissingTypes : new boolean[]{false, true}) {
                format.setAddMissingTypes(addMissingTypes);
                RDFJsonLDDocumentFormat standardFormat = new RDFJsonLDDocumentFormat();
                standardFormat.setAddMissingTypes(addMissingTypes);
                StringDocumentTarget standardOutput = new StringDocumentTarget();
                new RioJsonLDStorerFactory().createStorer()
                        .storeOntology(undeclared, standardOutput, standardFormat);
                OWLOntology reloaded = reload(save(undeclared, format));
                // Without type triples, OWL API can interpret the property as an annotation property.
                // Match its standard writer's round-trip behavior for the same flag.
                assertEquals(reload(standardOutput.toString()).getAxioms(), reloaded.getAxioms());
                assertEquals("The property declaration must follow addMissingTypes for " + format.getClass(),
                        addMissingTypes, reloaded.containsAxiom(declaration));
            }
        }
    }

    @Test
    public void managerPicksTheNewStorerBeforeTheBuiltInOne() {
        manager.getOntologyStorers().add(new ConfigurableJsonLdStorerFactory());
        for (OWLDocumentFormat format : new OWLDocumentFormat[]{new ConfigurableJsonLDDocumentFormat(), new RDFJsonLDDocumentFormat()}) {
            OWLStorerFactory first = null;
            for (OWLStorerFactory factory : manager.getOntologyStorers()) {
                if (factory.createStorer().canStoreOntology(format)) {
                    first = factory;
                    break;
                }
            }
            assertTrue("First storer for " + format + " should be ours", first instanceof ConfigurableJsonLdStorerFactory);
        }
    }

    private static JsonNode findNode(JsonNode root, String id) {
        for (JsonNode node : root.get("@graph")) {
            if (id.equals(node.path("@id").asText())) {
                return node;
            }
        }
        return null;
    }
}
