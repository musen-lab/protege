package org.protege.editor.owl.ui.ontology.imports;

import com.google.common.util.concurrent.*;
import org.protege.editor.core.log.LogBanner;
import org.protege.editor.core.ui.util.UIUtil;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OntologyManagerFactory;
import org.protege.editor.owl.model.io.ProgressDialogOntologyLoaderListener;
import org.protege.editor.owl.model.library.OntologyCatalogManager;
import org.protege.editor.owl.ui.ontology.imports.wizard.ImportInfo;
import org.protege.editor.owl.ui.util.ProgressDialog;
import org.protege.xmlcatalog.CatalogUtilities;
import org.protege.xmlcatalog.XMLCatalog;
import org.protege.xmlcatalog.entry.UriEntry;
import org.semanticweb.owlapi.io.IRIDocumentSource;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.model.parameters.OntologyCopy;
import org.semanticweb.owlapi.util.SimpleIRIMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * Matthew Horridge
 * Stanford Center for Biomedical Informatics Research
 * 12 May 16
 */
public class AddImportsStrategy {

    private final Logger logger = LoggerFactory.getLogger(AddImportsStrategy.class);

    private final OWLEditorKit editorKit;

    private final OWLOntology toOntology;

    private final Collection<ImportInfo> importInfo;

    private final ProgressDialog dlg = new ProgressDialog();

    private final ListeningExecutorService service = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor());

    public AddImportsStrategy(OWLEditorKit editorKit, OWLOntology toOntology, Collection<ImportInfo> importInfo) {
        this.editorKit = editorKit;
        this.toOntology = toOntology;
        this.importInfo = new ArrayList<>(importInfo);
    }

    public void addImports() {
        addImportsInOtherThread();
    }

    private void addImportsInOtherThread() {
        service.submit(() -> {
            try {
                Optional<XMLCatalog> projectCatalog = readProjectCatalog();
                Map<IRI, IRI> accepted = loadImportsInternal(projectCatalog);
                SwingUtilities.invokeLater(() -> applyImports(accepted, projectCatalog));
            } finally {
                dlg.setVisible(false);
            }
        });
        dlg.setVisible(true);
    }

    private Optional<XMLCatalog> readProjectCatalog() {
        OntologyCatalogManager catalogs = editorKit.getOWLModelManager().getOntologyCatalogManager();
        URI document = toOntology.getOWLOntologyManager().getOntologyDocumentIRI(toOntology).toURI();
        // A project opened without imports may not have registered its catalog yet.
        return UIUtil.isLocalFile(document)
                ? catalogs.readCatalog(new File(document).getParentFile()) : Optional.empty();
    }

    private Map<IRI, IRI> loadImportsInternal(Optional<XMLCatalog> projectCatalog) {
        OntologyCatalogManager catalogs = editorKit.getOWLModelManager().getOntologyCatalogManager();
        OWLOntologyIRIMapper catalogMapper = iri -> projectCatalog
                .map(catalog -> CatalogUtilities.getRedirect(iri.toURI(), catalog))
                .or(() -> catalogs.getRedirectForUri(iri.toURI())).map(IRI::create).orElse(null);
        Map<IRI, IRI> accepted = new LinkedHashMap<>();
        for (ImportInfo importParameters : importInfo) {
            logger.info(LogBanner.start("Importing ontology and imports closure"));
            logger.info("Processing {}", importParameters.getImportsDeclarationIRI());
            dlg.setMessage("Importing " + importParameters.getImportsDeclarationIRI());
            IRI importedOntologyDocumentIRI = importParameters.getImportsDeclarationIRI();
            URI physicalLocation = importParameters.getPhysicalLocation();

            OWLOntologyManager man = toOntology.getOWLOntologyManager();
            if (!man.contains(importParameters.getOntologyID())) {
                try {
                    OWLOntologyManager loadingManager = OntologyManagerFactory.createManager();
                    loadingManager.getIRIMappers().add(catalogMapper);
                    loadingManager.getIRIMappers().add(man.getIRIMappers());
                    // Earlier selections in this batch are still pending in the editor.
                    loadingManager.getIRIMappers().add(accepted::get);
                    loadingManager.getIRIMappers().add(
                            new SimpleIRIMapper(importedOntologyDocumentIRI, IRI.create(physicalLocation)));
                    ProgressDialogOntologyLoaderListener listener = new ProgressDialogOntologyLoaderListener(dlg, logger);
                    loadingManager.addOntologyLoaderListener(listener);
                    loadingManager.loadOntologyFromOntologyDocument(
                            new IRIDocumentSource(IRI.create(physicalLocation)),
                            new OWLOntologyLoaderConfiguration().setMissingImportHandlingStrategy(MissingImportHandlingStrategy.SILENT));
                    loadingManager.removeOntologyLoaderListener(listener);
//                        editorKit.getModelManager().fireEvent(EventType.ONTOLOGY_LOADED);
                    for(OWLOntology importedOntology : loadingManager.getOntologies()) {
                        IRI ontologyDocumentIRI = loadingManager.getOntologyDocumentIRI(importedOntology);
                        if (!man.contains(importedOntology.getOntologyID())) {
                            logger.info("Copying imported ontology: {}", ontologyDocumentIRI);
                            man.copyOntology(importedOntology, OntologyCopy.MOVE);
                        }
                        else {
                            logger.info("Not copying ontology {} as it is already loaded", ontologyDocumentIRI);
                        }
                    }
                    if (importParameters.getOntologyID() != null && !importParameters.getOntologyID().isAnonymous()) {
                        OWLOntology importedOnt = man.getOntology(importParameters.getOntologyID());
                        if (importedOnt == null) {
                            logger.warn("Imported ontology has unexpected id. " +
                                    "During imports processing we anticipated " + importParameters.getOntologyID());
                            continue;
                        }
                    }
                } catch (UnloadableImportException e) {
                    showLoadError("Could not load " + physicalLocation + " because its import "
                            + e.getImportsDeclaration().getIRI() + " could not be loaded.", e);
                    continue;
                } catch (OWLOntologyCreationException e) {
                    showLoadError("Could not load the ontology at " + physicalLocation, e);
                    continue;
                }
            }
            accepted.put(importedOntologyDocumentIRI, IRI.create(physicalLocation));
            logger.info(LogBanner.end());
        }
        return accepted;
    }

    private void applyImports(Map<IRI, IRI> accepted, Optional<XMLCatalog> projectCatalog) {
        logger.info("Adding imports statements");
        OWLDataFactory factory = toOntology.getOWLOntologyManager().getOWLDataFactory();
        List<OWLOntologyChange> changes = new ArrayList<>();
        for (IRI iri : accepted.keySet()) {
            changes.add(new AddImport(toOntology, factory.getOWLImportsDeclaration(iri)));
        }
        editorKit.getModelManager().applyChanges(changes);
        Set<OWLImportsDeclaration> declarations = toOntology.getImportsDeclarations();
        accepted.forEach((iri, location) -> {
            URI projectLocation = projectCatalog.map(catalog -> CatalogUtilities.getRedirect(iri.toURI(), catalog))
                    .orElse(iri.toURI());
            if (declarations.contains(factory.getOWLImportsDeclaration(iri)) && !location.toURI().equals(projectLocation)) {
                addImportMapping(toOntology, iri, location);
            }
        });
        logger.info("Finished adding imports");
    }

    private void showLoadError(String message, Exception cause) {
        logger.error(message, cause);
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(editorKit.getOWLWorkspace(),
                message, "Error loading ontology", JOptionPane.ERROR_MESSAGE));
    }

    private void addImportMapping(OWLOntology ontology, IRI importLocation, IRI physicalLocation) {
        OWLOntologyManager manager = ontology.getOWLOntologyManager();

        manager.getIRIMappers().add(new SimpleIRIMapper(importLocation, physicalLocation));
        IRI importersDocumentLocation = manager.getOntologyDocumentIRI(ontology);
        if (UIUtil.isLocalFile(importersDocumentLocation.toURI())) {
            File f = new File(importersDocumentLocation.toURI());
            XMLCatalog catalog = editorKit.getModelManager().addRootFolder(f.getParentFile());
            URI physicalUri = CatalogUtilities.relativize(physicalLocation.toURI(), catalog);
            catalog.addEntry(0, new UriEntry("Imports Wizard Entry", catalog, importLocation.toURI().toString(), physicalUri, null));
            try {
                CatalogUtilities.save(catalog, OntologyCatalogManager.getCatalogFile(f.getParentFile()));
            } catch (IOException e) {
                logger.warn("An error occurred whilst saving the catalog file: {}", e);
            }
        }
    }


}
