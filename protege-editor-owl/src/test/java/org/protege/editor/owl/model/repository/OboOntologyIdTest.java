package org.protege.editor.owl.model.repository;

import com.sun.net.httpserver.HttpServer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntologyID;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import org.semanticweb.owlapi.util.SimpleIRIMapper;

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class OboOntologyIdTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void versionedOntology() throws Exception {
        checkId("ontology: demo\ndata-version: releases/2026-12-01\n");
    }

    @Test
    public void unversionedOntology() throws Exception {
        checkId("ontology: demo\n");
    }

    @Test
    public void ontologyNamedByAbsoluteIri() throws Exception {
        checkId("ontology: http://example.org/demo.owl\ndata-version: v2\n");
    }

    @Test
    public void missingOntologyTag() throws Exception {
        checkId("");
    }

    @Test
    public void malformedTermAfterValidHeader() throws Exception {
        File child = folder.newFile("malformed.obo");
        String obo = "format-version: 1.2\nontology: demo\n\n[Term]\ninvalid term line\n";
        Files.write(child.toPath(), obo.getBytes(StandardCharsets.UTF_8));
        assertFalse(new MasterOntologyIDExtractor().getOntologyId(child.toURI()).isPresent());
    }

    private void checkId(String identityTags) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger requests = new AtomicInteger();
        server.createContext("/parent", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            IRI parent = IRI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/parent");
            File child = folder.newFile("child.obo");
            String obo = "format-version: 1.2\n" + identityTags + "import: " + parent
                    + "\n\n[Term]\nid: DEMO:0001\nname: Example\n";
            Files.write(child.toPath(), obo.getBytes(StandardCharsets.UTF_8));
            File localParent = folder.newFile("parent.ttl");
            String turtle = "<" + parent + "> a <http://www.w3.org/2002/07/owl#Ontology> .\n";
            Files.write(localParent.toPath(), turtle.getBytes(StandardCharsets.UTF_8));

            OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
            manager.getIRIMappers().add(new SimpleIRIMapper(parent, IRI.create(localParent)));
            OWLOntologyID loadedId = manager.loadOntologyFromOntologyDocument(child).getOntologyID();

            assertEquals(loadedId, new MasterOntologyIDExtractor().getOntologyId(child.toURI()).orNull());
            assertEquals(0, requests.get());
        } finally {
            server.stop(0);
        }
    }
}
