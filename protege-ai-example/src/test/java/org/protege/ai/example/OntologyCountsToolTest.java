package org.protege.ai.example;

import org.junit.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class OntologyCountsToolTest {

    @Test
    public void toolsExposeMetadataWithoutAccessingAnOntology() {
        var first = new OntologyCountsTool(() -> { throw new AssertionError("Metadata needs no ontology"); });
        var second = new OntologyCountsTool(() -> { throw new AssertionError("Metadata needs no ontology"); });
        assertEquals("example_ontology_counts", first.getName());
        assertEquals(first.getName(), second.getName());
        assertEquals(first.getDescription(), second.getDescription());
        assertFalse(first.getDescription().isBlank());
        assertSame(OntologyCountsResult.class, first.getOutputType());
        Class<OntologyCountsArguments> inputType = first.getInputType();
        assertSame(OntologyCountsArguments.class, inputType);
    }

    @Test
    public void countsPizzaAndFollowsActiveOntologyChanges() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        OWLOntology pizza;
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            assertNotNull(stream);
            pizza = manager.loadOntologyFromOntologyDocument(stream);
        }
        var active = new AtomicReference<>(pizza);
        var tool = new OntologyCountsTool(active::get);
        try {
            assertEquals(new OntologyCountsResult(pizza.getClassesInSignature().size(), pizza.getAxiomCount()),
                    tool.execute(new OntologyCountsArguments()));
            assertTrue(pizza.getClassesInSignature().size() > 0);
            active.set(manager.createOntology());
            assertEquals(new OntologyCountsResult(0, 0), tool.execute(new OntologyCountsArguments()));
        } finally {
            tool.dispose();
        }
    }
}
