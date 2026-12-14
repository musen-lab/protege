package org.protege.editor.owl.model.io.jsonld;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.JsonGenerator;
import org.semanticweb.owlapi.formats.RDFJsonLDDocumentFormat;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.util.AbstractOWLStorer;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * Saves ontologies as JSON-LD using the settings in {@link JsonLdPreferences}.
 * <p>
 * Compatible expanded output uses {@link StreamingJsonLdWriter} to sort statements on disk and
 * write nodes incrementally. Other configurations render RDF directly into a dataset,
 * preserving the supplied format's add-missing-types setting, then apply literal options,
 * context, compaction and other preferences through {@link JsonLdPostProcessor}.
 * These configurations still require whole-document processing and memory.
 */
public class ConfigurableJsonLdStorer extends AbstractOWLStorer {

    private static final long serialVersionUID = 1L;

    private final JsonLdPreferences prefs;

    /**
     * Creates a storer that reads the supplied settings when an ontology is saved.
     *
     * @param prefs the JSON-LD settings to apply
     */
    public ConfigurableJsonLdStorer(@Nonnull JsonLdPreferences prefs) {
        this.prefs = Objects.requireNonNull(prefs);
    }

    @Override
    public boolean canStoreOntology(@Nonnull OWLDocumentFormat format) {
        return format instanceof RDFJsonLDDocumentFormat;
    }

    @Override
    protected void storeOntology(@Nonnull OWLOntology ontology,
                                 @Nonnull Writer writer,
                                 @Nonnull OWLDocumentFormat format) throws OWLOntologyStorageException {
        try {
            if (StreamingJsonLdWriter.supports(prefs)) {
                try (StreamingJsonLdWriter streaming = new StreamingJsonLdWriter();
                     JsonGenerator generator = JsonLdPostProcessor.generator(prefs, writer)) {
                    streaming.render(ontology, format, generator);
                }
            } else {
                JsonLdPostProcessor.write(buildDocument(ontology, format), prefs, writer);
            }
        } catch (IOException e) {
            throw new OWLOntologyStorageException("Error writing JSON-LD", e);
        }
    }

    @Override
    protected void storeOntology(@Nonnull OWLOntology ontology,
                                 @Nonnull OutputStream os,
                                 @Nonnull OWLDocumentFormat format) throws OWLOntologyStorageException {
        try {
            if (StreamingJsonLdWriter.supports(prefs)) {
                try (StreamingJsonLdWriter streaming = new StreamingJsonLdWriter();
                     JsonGenerator generator = JsonLdPostProcessor.generator(prefs, os)) {
                    streaming.render(ontology, format, generator);
                }
            } else {
                JsonLdPostProcessor.write(buildDocument(ontology, format), prefs, os);
            }
        } catch (IOException e) {
            throw new OWLOntologyStorageException("Error writing JSON-LD", e);
        }
    }

    private JsonNode buildDocument(@Nonnull OWLOntology ontology,
                                   @Nonnull OWLDocumentFormat format) throws OWLOntologyStorageException {
        try {
            Object expanded = JsonLdPostProcessor.fromDataset(JsonLdDatasetBuilder.build(ontology, format), prefs);
            // Expanded files have no @context, so none is built (and a name clash can't stop the save)
            JsonLdContextBuilder contextBuilder = new JsonLdContextBuilder(prefs);
            Map<String, Object> context = prefs.getDocumentForm() == DocumentForm.EXPANDED
                    ? Collections.emptyMap()
                    : contextBuilder.build(ontology, format, JsonLdPostProcessor.usedIris(expanded));
            return JsonLdPostProcessor.shapeAndFinish(expanded, context, contextBuilder.getPrefixNames(), prefs);
        } catch (IOException e) {
            throw new OWLOntologyStorageException("Error processing JSON-LD", e);
        }
    }

}
