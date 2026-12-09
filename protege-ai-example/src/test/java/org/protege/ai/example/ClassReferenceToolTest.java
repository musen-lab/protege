package org.protege.ai.example;

import org.junit.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;

import java.util.List;

import static org.junit.Assert.*;

public class ClassReferenceToolTest {
    @Test
    public void returnsExistingAndUnknownClassReferencesWithoutChangingPizza() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            assertNotNull(stream);
            var ontology = manager.loadOntologyFromOntologyDocument(stream);
            var axioms = ontology.getAxioms();
            var tool = new ClassReferenceToolFactory().createTool(null);
            assertEquals("example_class_reference", tool.getName());
            assertSame(org.semanticweb.owlapi.model.OWLClass.class, tool.getInputType());
            assertSame(org.semanticweb.owlapi.model.OWLClass.class, tool.getOutputType());
            try {
                var known = ontology.getClassesInSignature().iterator().next().getIRI();
                var unknown = IRI.create("https://example.org/NotInPizza");
                assertFalse(ontology.containsClassInSignature(unknown));
                for (var iri : List.of(known, unknown)) {
                    var owlClass = manager.getOWLDataFactory().getOWLClass(iri);
                    assertSame(owlClass, tool.execute(owlClass));
                }
                assertEquals(axioms, ontology.getAxioms());
                assertFalse(ontology.containsClassInSignature(unknown));
            } finally {
                tool.dispose();
            }
        }
    }
}
