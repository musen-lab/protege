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
            var factory = new ClassReferenceToolFactory();
            var tool = factory.createTool(null);
            assertSame(factory.getDefinition(), tool.getDefinition());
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
