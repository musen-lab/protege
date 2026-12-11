package org.protege.editor.owl.model.repository;

import com.google.common.base.Optional;
import org.protege.editor.owl.model.repository.extractors.LastResortExtractor;
import org.protege.editor.owl.model.repository.extractors.OboExtractor;
import org.protege.editor.owl.model.repository.extractors.OntologyIdExtractor;
import org.protege.editor.owl.model.repository.extractors.RdfXmlExtractor;
import org.semanticweb.owlapi.model.OWLOntologyID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.List;
import java.util.ServiceConfigurationError;

public class MasterOntologyIDExtractor implements OntologyIdExtractor {

    private static final Logger logger = LoggerFactory.getLogger(MasterOntologyIDExtractor.class);

    private final List<OntologyIdExtractor> extractors;

    public MasterOntologyIDExtractor() {
        this(List.of(new RdfXmlExtractor(), new OboExtractor(), new LastResortExtractor()));
    }

    MasterOntologyIDExtractor(List<OntologyIdExtractor> extractors) {
        this.extractors = List.copyOf(extractors);
    }

    @Override
    public Optional<OWLOntologyID> getOntologyId(URI location) {
        for (OntologyIdExtractor extractor : extractors) {
            try {
                Optional<OWLOntologyID> id = extractor.getOntologyId(location);
                if (id.isPresent()) {
                    return id;
                }
            } catch (RuntimeException | StackOverflowError | LinkageError | ServiceConfigurationError | AssertionError e) {
                logger.warn("{} could not read the ontology ID from {}", extractor.getClass().getSimpleName(), location, e);
            }
        }
        return Optional.absent();
    }
}
