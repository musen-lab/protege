package org.protege.editor.owl.model.io.jsonld;

import org.junit.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.formats.TurtleDocumentFormat;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class JsonLdSaveBenchmarkTest {
    @Test
    public void turtleControlSavesAndReopensWithTheBenchmarkManager() throws Exception {
        OWLOntologyManager manager = JsonLdSaveBenchmark.createBenchmarkManager("turtle");
        String turtle = "@prefix ex: <urn:benchmark:> .\n"
                + "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                + "ex:ontology a owl:Ontology . ex:A a owl:Class; rdfs:subClassOf ex:B . ex:B a owl:Class .";
        OWLOntology source = manager.loadOntologyFromOntologyDocument(new StringDocumentSource(turtle));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        manager.saveOntology(source, new TurtleDocumentFormat(), output);
        assertTrue(output.size() > 0);
        OWLOntology reopened = OWLManager.createOWLOntologyManager().loadOntologyFromOntologyDocument(
                new StringDocumentSource(output.toString(StandardCharsets.UTF_8.name()),
                        IRI.create("urn:benchmark:output"), new TurtleDocumentFormat(), null));
        assertEquals(source.getOntologyID(), reopened.getOntologyID());
        assertEquals(source.getAxioms(), reopened.getAxioms());
    }
}
