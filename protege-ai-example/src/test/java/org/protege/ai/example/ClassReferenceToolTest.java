package org.protege.ai.example;

import org.junit.Test;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ToolStatus;
import org.protege.ai.core.OwlJsonSerializer;
import org.protege.ai.core.AgentToolInputContract;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;

import java.util.List;

import static org.junit.Assert.*;

public class ClassReferenceToolTest {
    @Test
    public void recordArgumentsProduceStructuredSuccessWithOwlRecordData() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            assertNotNull(stream);
            var ontology = manager.loadOntologyFromOntologyDocument(stream);
            var axioms = ontology.getAxioms();
            var tool = new ClassReferenceTool(manager.getOWLDataFactory());
            var mapper = ToolJsonConfiguration.createJsonMapper();
            var codec = new ToolJsonCodec(mapper.reader(), mapper.writer());
            var inputs = new AgentToolInputContract.Factory(mapper);
            var contract = inputs.forType(tool.getInputType());
            var processor = new AgentToolInputProcessor(codec);
            var serializer = new OwlJsonSerializer();
            assertSame(ClassReferenceArguments.class, tool.getInputType());
            try {
                var known = ontology.getClassesInSignature().iterator().next().getIRI();
                var unknown = IRI.create("https://example.org/NotInPizza");
                for (var iri : List.of(known, unknown)) {
                    var result = tool.execute(processor.process("{\"classIri\":\"" + iri + "\"}", contract));
                    assertTrue(result.isSuccess());
                    var data = (ClassReferenceResult) ((AgentToolResult.Success) result).data();
                    assertEquals(manager.getOWLDataFactory().getOWLClass(iri), data.owlClass());
                    var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(serializer.serialize(data.owlClass()));
                    assertEquals(ToolStatus.SUCCESS, result.status());
                    assertFalse(result.message().isBlank());
                    assertEquals("OWLClass", json.at("/value/type").asText());
                    assertEquals(iri.toString(), json.at("/value/iri").asText());
                    assertSame(data, ((AgentToolResult.Success) result).data());
                }
                assertEquals(axioms, ontology.getAxioms());
                assertFalse(ontology.containsClassInSignature(unknown));
            } finally { tool.dispose(); }
        }
    }

    @Test
    public void expectedIriProblemsReturnFailedRatherThanThrowing() {
        var tool = new ClassReferenceTool(OWLManager.getOWLDataFactory());
        for (String iri : List.of("", "Pizza", "https://example.org/a b", "https://example.org/%ZZ", "1:")) {
            var result = tool.execute(new ClassReferenceArguments(iri));
            assertTrue(result instanceof AgentToolResult.Failed);
            assertEquals(ToolStatus.INVALID_INPUT, result.status());
            assertFalse(result.message().isBlank());
        }
        assertFalse(tool.execute(new ClassReferenceArguments(null)).isSuccess());
        assertFalse(tool.execute(null).isSuccess());
    }
}
