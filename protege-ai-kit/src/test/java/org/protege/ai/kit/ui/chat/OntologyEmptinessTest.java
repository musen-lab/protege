package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.formats.RDFXMLDocumentFormat;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.model.parameters.Imports;

import static org.junit.Assert.*;

/** Locks down OWL API 5.5.1's native root isEmpty semantics rather than inventing a content count. */
public class OntologyEmptinessTest {
    @Test public void identifiersAndFormatAreEmptyButDeclarationsCount() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology(IRI.create("urn:empty:root"));
        manager.setOntologyFormat(ontology, new RDFXMLDocumentFormat());
        manager.applyChange(new SetOntologyID(ontology, new OWLOntologyID(IRI.create("urn:empty:renamed"))));
        assertTrue(ontology.isEmpty());
        var factory = manager.getOWLDataFactory();
        var declaration = factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:empty:class")));
        manager.addAxiom(ontology, declaration);
        assertEquals(0, ontology.getLogicalAxiomCount());
        assertFalse(ontology.isEmpty());
        manager.removeAxiom(ontology, declaration);
        assertTrue(ontology.isEmpty());
    }

    @Test public void ontologyAnnotationsCountEvenWithNoAxioms() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology();
        var factory = manager.getOWLDataFactory();
        var annotation = factory.getOWLAnnotation(factory.getRDFSComment(), factory.getOWLLiteral("Local annotation"));
        manager.applyChange(new AddOntologyAnnotation(ontology, annotation));
        assertEquals(0, ontology.getAxiomCount());
        assertFalse(ontology.isEmpty());
        manager.applyChange(new RemoveOntologyAnnotation(ontology, annotation));
        assertTrue(ontology.isEmpty());
    }

    @Test public void annotationAssertionAxiomsCountWithoutLogicalAxioms() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology();
        var factory = manager.getOWLDataFactory();
        var label = factory.getOWLAnnotationAssertionAxiom(factory.getRDFSLabel(), IRI.create("urn:empty:subject"), factory.getOWLLiteral("Label"));
        manager.addAxiom(ontology, label);
        assertEquals(0, ontology.getLogicalAxiomCount());
        assertFalse(ontology.isEmpty());
        manager.removeAxiom(ontology, label);
        assertTrue(ontology.isEmpty());
    }

    @Test public void logicalAxiomsCount() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology();
        var factory = manager.getOWLDataFactory();
        var axiom = factory.getOWLSubClassOfAxiom(factory.getOWLClass(IRI.create("urn:empty:a")), factory.getOWLClass(IRI.create("urn:empty:b")));
        manager.addAxiom(ontology, axiom);
        assertFalse(ontology.isEmpty());
        manager.removeAxiom(ontology, axiom);
        assertTrue(ontology.isEmpty());
    }

    @Test public void importDeclarationsAndImportedContentDoNotMakeRootNonempty() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var root = manager.createOntology();
        var imported = manager.createOntology(IRI.create("urn:empty:imported"));
        var factory = manager.getOWLDataFactory();
        manager.addAxiom(imported, factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:empty:class"))));
        manager.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(IRI.create("urn:empty:imported"))));
        assertFalse(imported.isEmpty());
        assertTrue(root.getAxiomCount(Imports.INCLUDED) > 0);
        assertFalse(root.getImportsDeclarations().isEmpty());
        assertTrue(root.isEmpty());
    }
}
