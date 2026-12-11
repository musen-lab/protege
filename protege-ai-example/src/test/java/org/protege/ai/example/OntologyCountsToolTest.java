package org.protege.ai.example;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.ErrorCode;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.InvalidToolArgumentsException;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.AddImport;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.List;

import static org.junit.Assert.*;

public class OntologyCountsToolTest {
    @Test
    public void metadataUsesAnInputRecordWithoutRequiringALoadedOntology() {
        var manager = OWLManager.createOWLOntologyManager();
        var tool = new OntologyCountsTool(manager);
        assertEquals("getOntologyCounts", tool.getName());
        assertTrue(tool.getDescription().contains("including imports"));
        assertSame(OntologyCountsArguments.class, tool.getInputType());
        assertTrue(tool.getInputType().isRecord());
        assertTrue(manager.getOntologies().isEmpty());
    }

    @Test
    public void successReturnsJsonForTheRequestedLoadedOntologyAndReflectsChanges() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        OWLOntology pizza;
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            assertNotNull(stream);
            pizza = manager.loadOntologyFromOntologyDocument(stream);
        }
        var other = manager.createOntology(IRI.create("https://example.org/other"));
        var tool = new OntologyCountsTool(manager);
        int pizzaClasses = pizza.getClassesInSignature().size();
        int pizzaAxioms = pizza.getAxiomCount();
        assertTrue(pizzaClasses > 0);
        assertTrue(pizzaAxioms > 0);
        try {
            assertCounts(tool, pizza, pizzaClasses, pizzaAxioms);
            assertCounts(tool, other, 0, 0);
            var factory = manager.getOWLDataFactory();
            manager.addAxiom(other, factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("https://example.org/Other"))));
            assertCounts(tool, other, 1, 1);
            assertCounts(tool, pizza, pizzaClasses, pizzaAxioms);
        } finally {
            tool.dispose();
        }
    }

    @Test
    public void missingOntologyOrArgumentsThrowCodedFailures() {
        var tool = new OntologyCountsTool(OWLManager.createOWLOntologyManager());
        var missing = assertThrows(AgentToolException.class,
                () -> tool.execute(new OntologyCountsArguments("https://example.org/missing")));
        assertEquals(ErrorCode.NOT_FOUND.name(), missing.getErrorCode());
        assertFalse(missing.getMessage().isBlank());
        var absent = assertThrows(AgentToolException.class, () -> tool.execute(null));
        assertEquals(ErrorCode.INVALID_ARGUMENTS.name(), absent.getErrorCode());
        assertFalse(absent.getMessage().isBlank());
        var invalid = assertThrows(AgentToolException.class,
                () -> tool.execute(new OntologyCountsArguments(null)));
        assertEquals(ErrorCode.INVALID_ARGUMENTS.name(), invalid.getErrorCode());
        assertFalse(invalid.getMessage().isBlank());
    }

    @Test
    public void countsIncludeLoadedImportsAsAdvertisedWithoutChangingOntologies() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var root = manager.createOntology(IRI.create("https://example.org/root"));
        var imported = manager.createOntology(IRI.create("https://example.org/imported"));
        var factory = manager.getOWLDataFactory();
        manager.addAxiom(root, factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("https://example.org/A"))));
        for (String name : List.of("B", "C")) {
            manager.addAxiom(imported, factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("https://example.org/" + name))));
        }
        manager.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(imported.getOntologyID().getOntologyIRI().orElseThrow())));
        assertEquals(2, root.getImportsClosure().size());
        var originalImportedAxioms = imported.getAxioms();
        assertCounts(new OntologyCountsTool(manager), root, 3, 3);
        assertEquals(originalImportedAxioms, imported.getAxioms());
    }

    @Test
    public void jsonInputContractRequiresAnOntologyIriAndBindsTheSuppliedValue() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology(IRI.create("https://example.org/input"));
        var tool = new OntologyCountsTool(manager);
        var mapper = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(mapper.reader(), mapper.writer());
        var contract = new AgentToolInputContractFactory(mapper).forType(tool.getInputType());
        var processor = new AgentToolInputProcessor(codec);
        String iri = ontology.getOntologyID().getOntologyIRI().orElseThrow().toString();
        var arguments = processor.process(codec.serialize(new OntologyCountsArguments(iri)), contract);
        assertEquals(new OntologyCountsArguments(iri), arguments);
        assertEquals(iri, arguments.getOntologyIri());
        var schema = mapper.readTree(contract.getInputSchema());
        assertEquals("[\"ontologyIri\"]", schema.path("required").toString());
        assertTrue(schema.at("/properties/ontologyIri/description").asText().contains("declared IRI"));
        assertEquals(0, mapper.readTree(tool.execute(arguments)).path("axiomCount").asInt());
        for (String input : List.of("{}", "{\"ontologyIri\":null}", "{\"ontologyIri\":42}")) {
            assertThrows(input, InvalidToolArgumentsException.class, () -> processor.process(input, contract));
        }
    }

    @Test
    public void constructorRejectsAMissingManager() {
        assertThrows(NullPointerException.class, () -> new OntologyCountsTool(null));
    }

    private void assertCounts(OntologyCountsTool tool, OWLOntology ontology, int classes, int axioms) throws Exception {
        var originalAxioms = ontology.getAxioms();
        String iri = ontology.getOntologyID().getOntologyIRI().orElseThrow().toString();
        var json = new ObjectMapper().readTree(tool.execute(new OntologyCountsArguments(iri)));
        assertTrue(json.isObject());
        assertEquals(2, json.size());
        assertTrue(json.path("classCount").isIntegralNumber());
        assertTrue(json.path("axiomCount").isIntegralNumber());
        assertEquals(classes, json.path("classCount").asInt());
        assertEquals(axioms, json.path("axiomCount").asInt());
        assertEquals(originalAxioms, ontology.getAxioms());
    }
}
