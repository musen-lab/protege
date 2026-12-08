package org.protege.editor.owl.model.repository.extractors;

import com.google.common.base.Optional;
import org.obolibrary.obo2owl.OWLAPIObo2Owl;
import org.obolibrary.oboformat.model.Clause;
import org.obolibrary.oboformat.model.Frame;
import org.obolibrary.oboformat.model.OBODoc;
import org.obolibrary.oboformat.parser.OBOFormatConstants.OboFormatTag;
import org.obolibrary.oboformat.parser.OBOFormatParser;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLOntologyCreationException;
import org.semanticweb.owlapi.model.OWLOntologyID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;

/** Reads the identity of a local OBO document without loading the ontologies it imports. */
public class OboExtractor implements OntologyIdExtractor {

    private static final Logger logger = LoggerFactory.getLogger(OboExtractor.class);

    @Override
    public Optional<OWLOntologyID> getOntologyId(URI location) {
        if (!"file".equalsIgnoreCase(location.getScheme()) || location.getPath() == null
                || !location.getPath().toLowerCase(Locale.ROOT).endsWith(".obo")) {
            return Optional.absent();
        }
        try {
            OBOFormatParser parser = new OBOFormatParser();
            parser.setFollowImports(false);
            Frame header = parser.parse(new File(location)).getHeaderFrame();
            if (header.getClause(OboFormatTag.TAG_FORMAT_VERSION) == null
                    && header.getClause(OboFormatTag.TAG_ONTOLOGY) == null
                    && header.getClause(OboFormatTag.TAG_IMPORT) == null) {
                return Optional.absent();
            }

            // The OBO converter derives the ID from the header, but fetches any imports it sees.
            Frame localHeader = new Frame(Frame.FrameType.HEADER);
            for (Clause clause : header.getClauses()) {
                if (!OboFormatTag.TAG_IMPORT.getTag().equals(clause.getTag())) {
                    localHeader.addClause(clause);
                }
            }
            OBODoc document = new OBODoc();
            document.setHeaderFrame(localHeader);
            OWLAPIObo2Owl converter = new OWLAPIObo2Owl(OWLManager.createOWLOntologyManager());
            return Optional.of(converter.convert(document).getOntologyID());
        } catch (IOException | OWLOntologyCreationException | RuntimeException e) {
            logger.debug("Could not read OBO ontology ID from " + location, e);
            return Optional.absent();
        }
    }
}
