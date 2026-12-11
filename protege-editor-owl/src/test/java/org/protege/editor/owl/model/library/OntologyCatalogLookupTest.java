package org.protege.editor.owl.model.library;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.protege.xmlcatalog.CatalogUtilities;
import org.protege.xmlcatalog.XMLCatalog;

import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.*;

public class OntologyCatalogLookupTest {

    @Rule
    public TemporaryFolder folders = new TemporaryFolder();

    private final OntologyCatalogManager catalogs = new OntologyCatalogManager(List.of());

    @Test
    public void readsUnregisteredCatalogWithoutChangingTheActiveFolder() throws Exception {
        File active = folders.newFolder("active");
        XMLCatalog loaded = catalogs.addFolder(active);
        File project = folders.newFolder("project");
        File file = OntologyCatalogManager.getCatalogFile(project);
        String xml = "<catalog xmlns=\"urn:oasis:names:tc:entity:xmlns:xml:catalog\">"
                + "<uri name=\"urn:test:dep\" uri=\"dep.ttl\"/></catalog>";
        Files.writeString(file.toPath(), xml);

        XMLCatalog catalog = catalogs.readCatalog(project).get();

        assertEquals(new File(project, "dep.ttl").toURI(), CatalogUtilities.getRedirect(URI.create("urn:test:dep"), catalog));
        assertEquals(xml, Files.readString(file.toPath()));
        assertEquals(Optional.of(active.toPath()), catalogs.getCurrentCatalogDirectory());
        assertEquals(List.of(loaded), catalogs.getAllCatalogs());
        assertSame(loaded, catalogs.readCatalog(active).get());
    }

    @Test
    public void readingFolderWithoutCatalogLeavesItUntouched() throws Exception {
        File project = folders.newFolder("project");
        assertFalse(catalogs.readCatalog(project).isPresent());
        assertFalse(OntologyCatalogManager.getCatalogFile(project).exists());
        assertFalse(catalogs.getCurrentCatalogDirectory().isPresent());
    }
}
