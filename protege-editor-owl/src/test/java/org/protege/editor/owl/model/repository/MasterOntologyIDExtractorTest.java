package org.protege.editor.owl.model.repository;

import com.google.common.base.Optional;
import com.sun.net.httpserver.HttpServer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLOntologyID;

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class MasterOntologyIDExtractorTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void triesNextReaderAfterParserStackOverflow() {
        OWLOntologyID expected = new OWLOntologyID(IRI.create("urn:test:child"));
        MasterOntologyIDExtractor extractor = new MasterOntologyIDExtractor(List.of(
                location -> { throw new StackOverflowError(); },
                location -> Optional.of(expected)));
        assertEquals(expected, extractor.getOntologyId(folder.getRoot().toURI()).get());
    }

    @Test
    public void returnsAbsentWhenParserModulesCannotLoad() {
        MasterOntologyIDExtractor extractor = new MasterOntologyIDExtractor(List.of(
                location -> { throw new NoClassDefFoundError(); },
                location -> { throw new ServiceConfigurationError("missing parser"); }));
        assertFalse(extractor.getOntologyId(folder.getRoot().toURI()).isPresent());
    }

    @Test(expected = OutOfMemoryError.class)
    public void propagatesFatalVmErrors() {
        MasterOntologyIDExtractor extractor = new MasterOntologyIDExtractor(List.of(
                location -> { throw new OutOfMemoryError("simulated"); }));
        extractor.getOntologyId(folder.getRoot().toURI());
    }

    @Test
    public void readsVersionedTurtleIdWithoutRequestingImports() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger requests = new AtomicInteger();
        server.createContext("/parent", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String parent = "http://127.0.0.1:" + server.getAddress().getPort() + "/parent";
            String turtle = "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n"
                    + "<urn:test:child> a owl:Ontology ; owl:versionIRI <urn:test:v1> ; "
                    + "owl:imports <" + parent + "> .";
            File child = folder.newFile("child.ttl");
            Files.write(child.toPath(), turtle.getBytes(StandardCharsets.UTF_8));

            OWLOntologyID id = new MasterOntologyIDExtractor().getOntologyId(child.toURI()).get();
            assertEquals(IRI.create("urn:test:child"), id.getOntologyIRI().get());
            assertEquals(IRI.create("urn:test:v1"), id.getVersionIRI().get());
            assertEquals(0, requests.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void readsManchesterIdWithReachableImport() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String parent = "http://127.0.0.1:" + server.getAddress().getPort() + "/parent";
        String rdf = "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" "
                + "xmlns:owl=\"http://www.w3.org/2002/07/owl#\">"
                + "<owl:Ontology rdf:about=\"" + parent + "\"/></rdf:RDF>";
        byte[] document = rdf.getBytes(StandardCharsets.UTF_8);
        server.createContext("/parent", exchange -> {
            try {
                exchange.getResponseHeaders().set("Content-Type", "application/rdf+xml");
                exchange.sendResponseHeaders(200, document.length);
                exchange.getResponseBody().write(document);
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            File child = folder.newFile("child.omn");
            String manchester = "Ontology: <urn:test:child>\nImport: <" + parent + ">\n";
            Files.write(child.toPath(), manchester.getBytes(StandardCharsets.UTF_8));

            OWLOntologyID id = new MasterOntologyIDExtractor().getOntologyId(child.toURI()).get();
            assertEquals(IRI.create("urn:test:child"), id.getOntologyIRI().get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void returnsAbsentForMissingFile() {
        File missing = new File(folder.getRoot(), "missing.ttl");
        assertFalse(new MasterOntologyIDExtractor().getOntologyId(missing.toURI()).isPresent());
    }
}
