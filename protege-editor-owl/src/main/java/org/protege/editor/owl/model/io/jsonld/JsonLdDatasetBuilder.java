package org.protege.editor.owl.model.io.jsonld;

import com.github.jsonldjava.core.RDFDataset;
import org.semanticweb.owlapi.io.RDFLiteral;
import org.semanticweb.owlapi.io.RDFNode;
import org.semanticweb.owlapi.io.RDFResource;
import org.semanticweb.owlapi.model.OWLDocumentFormat;
import org.semanticweb.owlapi.model.OWLOntology;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Objects;

/**
 * Builds RDF directly for configurable saves, avoiding a JSON-LD draft and its reparse.
 * Unlike expanded streaming output, this path still holds the complete dataset in memory.
 */
final class JsonLdDatasetBuilder {

    private JsonLdDatasetBuilder() {
    }

    static RDFDataset build(OWLOntology ontology, OWLDocumentFormat format) throws IOException {
        // Rendering can repeat statements across entity graphs. Hash-based deduplication also
        // preserves list-cell usage counts when jsonld-java reconstructs RDF collections.
        Set<QuadKey> triples = new LinkedHashSet<>();
        new OntologyRdfRenderer(ontology, format, triple -> {
            String subject = id(triple.getSubject());
            String predicate = triple.getPredicate().getIRI().toString();
            RDFNode object = triple.getObject();
            if (object instanceof RDFLiteral) {
                RDFLiteral literal = (RDFLiteral) object;
                String language = literal.getLang().isEmpty() ? null : literal.getLang();
                String datatype = language != null
                        ? "http://www.w3.org/1999/02/22-rdf-syntax-ns#langString"
                        : literal.isPlainLiteral() ? "http://www.w3.org/2001/XMLSchema#string"
                        : literal.getDatatype().toString();
                triples.add(new QuadKey(new RDFDataset.Quad(subject, predicate, literal.getLexicalValue(),
                        datatype, language, null)));
            } else {
                triples.add(new QuadKey(new RDFDataset.Quad(subject, predicate, id((RDFResource) object), null)));
            }
        }).render();
        RDFDataset dataset = new RDFDataset();
        ArrayList<RDFDataset.Quad> quads = new ArrayList<>(triples.size());
        for (QuadKey triple : triples) {
            quads.add(triple.quad);
        }
        dataset.put("@default", quads);
        return dataset;
    }

    private static String id(RDFResource resource) {
        return resource.isAnonymous() ? "_:" + resource.getNodeIDValue() : resource.getIRI().toString();
    }

    // Quad implements Comparable, but its comparison dereferences a null default-graph
    // name when HashMap treeifies a collision bucket. A non-Comparable key avoids that
    // library bug; an ordered hash also avoids Quad's map hash collisions for swapped terms.
    private static final class QuadKey {
        private final RDFDataset.Quad quad;

        QuadKey(RDFDataset.Quad quad) {
            this.quad = quad;
        }

        @Override
        public int hashCode() {
            RDFDataset.Node object = quad.getObject();
            return Objects.hash(quad.getSubject().getValue(), quad.getPredicate().getValue(),
                    object.getValue(), object.getDatatype(), object.getLanguage(), object.isLiteral());
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof QuadKey && quad.equals(((QuadKey) other).quad);
        }
    }
}
