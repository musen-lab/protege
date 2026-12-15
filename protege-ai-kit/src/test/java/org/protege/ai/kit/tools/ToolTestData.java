package org.protege.ai.kit.tools;

import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

final class ToolTestData {
    final OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
    final OWLDataFactory factory = manager.getOWLDataFactory();
    final OWLOntology root;
    final OWLOntology imported;
    final ToolJsonCodec codec;

    ToolTestData() throws Exception {
        root = manager.createOntology(IRI.create("https://example.org/root"));
        imported = manager.createOntology(IRI.create("https://example.org/imported"));
        manager.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(IRI.create("https://example.org/imported"))));
        var mapper = ToolJsonConfiguration.createJsonMapper();
        codec = new ToolJsonCodec(mapper.reader(), mapper.writer());
    }

    OWLClass cls(String name) {
        return factory.getOWLClass(IRI.create("https://example.org/" + name));
    }

    void declare(OWLOntology ontology, OWLEntity entity) {
        manager.addAxiom(ontology, factory.getOWLDeclarationAxiom(entity));
    }

    void label(OWLOntology ontology, OWLEntity entity, String label, String language) {
        manager.addAxiom(ontology, factory.getOWLAnnotationAssertionAxiom(factory.getRDFSLabel(), entity.getIRI(),
                language.isEmpty() ? factory.getOWLLiteral(label) : factory.getOWLLiteral(label, language)));
    }

    EntityResults read(String output) {
        return codec.deserialize(output, EntityResults.class);
    }
}
