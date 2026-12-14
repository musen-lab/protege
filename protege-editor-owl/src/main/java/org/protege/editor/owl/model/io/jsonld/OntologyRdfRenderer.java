package org.protege.editor.owl.model.io.jsonld;

import org.semanticweb.owlapi.io.RDFResource;
import org.semanticweb.owlapi.io.RDFTriple;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.rdf.RDFRendererBase;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Uses only OWL API's exported types, without RioRenderer's global rendered-statement set. */
final class OntologyRdfRenderer extends RDFRendererBase {

    interface TripleConsumer {
        void accept(RDFTriple triple) throws IOException;
    }

    private final TripleConsumer consumer;

    OntologyRdfRenderer(OWLOntology ontology, OWLDocumentFormat format, TripleConsumer consumer) {
        super(ontology, format);
        this.consumer = consumer;
    }

    @Override
    public void render(RDFResource root, boolean rootNode) throws IOException {
        Set<RDFResource> visited = new HashSet<>();
        ArrayDeque<RDFResource> work = new ArrayDeque<>();
        visited.add(root);
        work.add(root);
        while (!work.isEmpty()) {
            checkCancelled();
            for (RDFTriple triple : getRDFGraph().getTriplesForSubject(work.removeFirst())) {
                consumer.accept(triple);
                if (triple.getObject() instanceof RDFResource) {
                    RDFResource next = (RDFResource) triple.getObject();
                    if (!getRDFGraph().getTriplesForSubject(next).isEmpty() && visited.add(next)) {
                        work.add(next);
                    }
                }
            }
        }
    }

    @Override protected void beginDocument() { }
    @Override protected void endDocument() { }
    @Override protected void writeAnnotationPropertyComment(OWLAnnotationProperty property) { }
    @Override protected void writeDataPropertyComment(OWLDataProperty property) { }
    @Override protected void writeObjectPropertyComment(OWLObjectProperty property) { }
    @Override protected void writeClassComment(OWLClass cls) { }
    @Override protected void writeDatatypeComment(OWLDatatype datatype) { }
    @Override protected void writeIndividualComments(OWLNamedIndividual individual) { }
    @Override protected void writeBanner(String banner) { }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("JSON-LD rendering was cancelled");
        }
    }
}
