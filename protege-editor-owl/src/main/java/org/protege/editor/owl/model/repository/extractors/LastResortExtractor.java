package org.protege.editor.owl.model.repository.extractors;

import com.google.common.base.Optional;
import org.protege.editor.owl.model.OntologyManagerFactory;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.io.IRIDocumentSource;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyID;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.model.OWLOntologyLoaderConfiguration;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;

public class LastResortExtractor implements OntologyIdExtractor {

    private Logger log = LoggerFactory.getLogger(LastResortExtractor.class);

    public Optional<OWLOntologyID> getOntologyId(URI location) {
        SkipImports configuration = new SkipImports();
        Optional<OWLOntologyID> id = load(location, configuration);
        if (!id.isPresent() && configuration.skippedImport) {
            // The Manchester parser needs the imported ontology to resolve entity names.
            return load(location, new OWLOntologyLoaderConfiguration());
        }
        return id;
    }

    private Optional<OWLOntologyID> load(URI location, OWLOntologyLoaderConfiguration configuration) {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OntologyManagerFactory.addJsonLdSupport(manager);
        try {
            OWLOntology ontology = manager.loadOntologyFromOntologyDocument(
                    new IRIDocumentSource(IRI.create(location)), configuration);
            return Optional.of(ontology.getOntologyID());
        }
        catch (OWLOntologyCreationException | RuntimeException | AssertionError e) {
            // With assertions enabled, the Manchester parser throws AssertionError for a skipped import.
            log.info("Exception caught trying to get ontology id for " + location, e);
            return Optional.absent();
        }
    }

    private static class SkipImports extends OWLOntologyLoaderConfiguration {
        private boolean skippedImport;

        @Override
        public boolean isIgnoredImport(IRI iri) {
            skippedImport = true;
            return true;
        }
    }
}
