package org.protege.ai.example;

import org.junit.Test;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ToolStatus;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class OntologyCountsToolTest {
    @Test
    public void metadataUsesAnInputRecordWithoutAccessingAnOntology() {
        var tool = new OntologyCountsTool(() -> { throw new AssertionError("Metadata needs no ontology"); });
        assertEquals("example_ontology_counts", tool.getName());
        assertFalse(tool.getDescription().isBlank());
        assertSame(OntologyCountsArguments.class, tool.getInputType());
        assertTrue(tool.getInputType().isRecord());
    }

    @Test
    public void successCarriesCountsAndFollowsActiveOntologyChanges() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        OWLOntology pizza;
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            assertNotNull(stream);
            pizza = manager.loadOntologyFromOntologyDocument(stream);
        }
        var active = new AtomicReference<>(pizza);
        var tool = new OntologyCountsTool(active::get);
        try {
            var first = (AgentToolResult.Success) tool.execute(new OntologyCountsArguments());
            assertEquals(new OntologyCountsResult(pizza.getClassesInSignature().size(), pizza.getAxiomCount()), first.data());
            assertTrue(first.isSuccess());
            active.set(manager.createOntology());
            var second = (AgentToolResult.Success) tool.execute(new OntologyCountsArguments());
            assertEquals(new OntologyCountsResult(0, 0), second.data());
        } finally { tool.dispose(); }
    }

    @Test
    public void missingOntologyOrArgumentsProduceExpectedFailures() {
        var tool = new OntologyCountsTool(() -> null);
        assertEquals(ToolStatus.TOOL_ERROR, tool.execute(new OntologyCountsArguments()).status());
        assertFalse(tool.execute(new OntologyCountsArguments()).isSuccess());
        assertEquals(ToolStatus.INVALID_INPUT, tool.execute(null).status());
    }
}
