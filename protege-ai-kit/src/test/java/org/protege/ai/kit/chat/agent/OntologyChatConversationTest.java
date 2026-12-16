package org.protege.ai.kit.chat.agent;

import com.sun.net.httpserver.HttpServer;
import org.junit.Test;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.ai.kit.tools.FindEntitiesTool;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Loopback only: validates actual client wire configuration without a provider/account. */
public class OntologyChatConversationTest {
    @Test public void validatesConfigurationWithoutNetworkOrSecretDiagnostics() {
        for (String endpoint : List.of("", "file:///tmp/model", "https://u:secret@host/v1", "https://host/v1?key=secret",
                "https://host/v1#secret", "http://localhost:65536/v1", "v1/chat/completions", "http:/localhost/v1",
                "https://host/v1/chat/completions?key=secret", "https://host/v1/chat/completions/#secret")) {
            var failure = assertThrows(IllegalArgumentException.class,
                    () -> new ModelConnection(endpoint, "model", 30, null, null));
            assertFalse(failure.getMessage().contains("secret"));
        }
        assertThrows(IllegalArgumentException.class, () -> new ModelConnection("http://localhost/v1", "", 30, null, null));
        for (int seconds : new int[]{0, 121}) assertThrows(IllegalArgumentException.class,
                () -> new ModelConnection("http://localhost/v1", "model", seconds, null, null));
        for (double temperature : new double[]{-0.1, 2.1, Double.NaN, Double.POSITIVE_INFINITY}) assertThrows(IllegalArgumentException.class,
                () -> new ModelConnection("http://localhost/v1", "model", 30, temperature, null));
        assertThrows(IllegalArgumentException.class,
                () -> new ModelConnection("http://localhost/v1", "model", 30, null, "synthetic\n".toCharArray()));
        var local = new ModelConnection(" http://localhost:9999/v1 ", " local-model ", 30, null, new char[0]);
        assertEquals("http://localhost:9999/v1/", local.baseUrl());
        assertNull(local.apiKey());
        assertEquals("local-model", local.model());
    }

    @Test public void normalizesCompleteApiUrlsOfflineIncludingTheRequestedStanfordUrl() {
        var stanford = new ModelConnection("https://aiapi-prod.stanford.edu/v1/chat/completions", "configured-model", 30, null, null);
        assertEquals("https://aiapi-prod.stanford.edu/v1/", stanford.baseUrl());
        assertEquals("https://example.org/", new ModelConnection("https://example.org/chat/completions/", "model", 30, null, null).baseUrl());
        assertEquals("https://example.org/proxy%2Fteam//v1/", new ModelConnection(
                "https://example.org/proxy%2Fteam//v1/chat/completions///", "model", 30, null, null).baseUrl());
    }

    @Test public void actualClientUsesExactPathsForBaseAndCompleteUrlsIncludingCustomPrefixes() throws Exception {
        var paths = new CopyOnWriteArrayList<String>();
        var methods = new CopyOnWriteArrayList<String>();
        var unauthenticated = new CopyOnWriteArrayList<Boolean>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().getRawPath());
            methods.add(exchange.getRequestMethod());
            unauthenticated.add(exchange.getRequestHeaders().getFirst("Authorization") == null);
            exchange.getRequestBody().readAllBytes();
            byte[] body = ("{\"id\":\"local-path-test\",\"object\":\"chat.completion\",\"model\":\"local-model\","
                    + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();
        var registry = mock(ToolRegistry.class);
        when(registry.listTools()).thenReturn(List.of());
        String origin = "http://127.0.0.1:" + server.getAddress().getPort();
        record EndpointCase(String inputPath, String requestPath) {}
        var cases = List.of(
                new EndpointCase("/v1", "/v1/chat/completions"),
                new EndpointCase("/v1/", "/v1/chat/completions"),
                new EndpointCase("/v1/chat/completions", "/v1/chat/completions"),
                new EndpointCase("/v1/chat/completions/", "/v1/chat/completions"),
                new EndpointCase("/v1/chat/completions///", "/v1/chat/completions"),
                new EndpointCase("", "/chat/completions"),
                new EndpointCase("/", "/chat/completions"),
                new EndpointCase("/chat/completions", "/chat/completions"),
                new EndpointCase("/gateway/team/openai/v1", "/gateway/team/openai/v1/chat/completions"),
                new EndpointCase("/gateway/team/openai/v1/", "/gateway/team/openai/v1/chat/completions"),
                new EndpointCase("/gateway/team/openai/v1/chat/completions/", "/gateway/team/openai/v1/chat/completions"),
                new EndpointCase("/gateway/chat/completions-proxy/v1", "/gateway/chat/completions-proxy/v1/chat/completions"),
                new EndpointCase("/gateway%2Fteam/v1/chat/completions", "/gateway%2Fteam/v1/chat/completions"),
                new EndpointCase("/gateway//v1/chat/completions", "/gateway//v1/chat/completions"),
                new EndpointCase("/gateway//", "/gateway//chat/completions"));
        try {
            for (var entry : cases) {
                int previous = paths.size();
                var connection = new ModelConnection(origin + entry.inputPath(), "local-model", 5, null, null);
                try (var conversation = OntologyChatConversation.create(connection, registry, () -> true)) {
                    assertEquals("Client creation must not send a request", previous, paths.size());
                    assertEquals("ok", conversation.reply("local path check"));
                }
                assertEquals(previous + 1, paths.size());
                assertEquals(entry.inputPath(), entry.requestPath(), paths.getLast());
                assertEquals("POST", methods.getLast());
                assertTrue(unauthenticated.getLast());
            }
            for (String suffix : List.of("/v1/chat/completions?key=secret", "/v1/chat/completions#secret")) {
                assertThrows(IllegalArgumentException.class, () -> new ModelConnection(origin + suffix, "local-model", 5, null, null));
            }
            assertEquals("Invalid URLs must not send requests", cases.size(), paths.size());
        } finally { server.stop(0); }
    }

    @Test public void configuredRequestTimeoutBoundsLocalProviderWaitWithoutRetry() throws Exception {
        var release = new CountDownLatch(1);
        var count = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var serverWorker = Executors.newSingleThreadExecutor();
        server.setExecutor(serverWorker);
        server.createContext("/v1/chat/completions", exchange -> {
            count.incrementAndGet();
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.start();
        var registry = mock(ToolRegistry.class);
        when(registry.listTools()).thenReturn(List.of());
        var config = new ModelConnection("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "local", 1, null, null);
        try (var conversation = OntologyChatConversation.create(config, registry, () -> true)) {
            assertEquals(0, count.get());
            assertThrows(RuntimeException.class, () -> conversation.reply("local timeout test"));
            assertEquals(1, count.get());
        } finally {
            release.countDown(); server.stop(0); serverWorker.shutdownNow();
        }
    }

    @Test public void actualOpenAiClientSendsConfiguredModelSchemaAndToolResultsOnlyOnReply() throws Exception {
        var json = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(json.reader(), json.writer());
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology();
        var cls = manager.getOWLDataFactory().getOWLClass(IRI.create("https://example.org/Shared"));
        manager.addAxiom(ontology, manager.getOWLDataFactory().getOWLDeclarationAxiom(cls));
        var tool = new FindEntitiesTool(() -> ontology, codec);
        var registry = mock(ToolRegistry.class);
        when(registry.listTools()).thenReturn(List.of(tool.getName()));
        when(registry.findTool(tool.getName())).thenReturn(Optional.of(tool));
        var requests = new CopyOnWriteArrayList<com.fasterxml.jackson.databind.JsonNode>();
        var paths = new CopyOnWriteArrayList<String>();
        var authorized = new CopyOnWriteArrayList<Boolean>();
        var count = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            authorized.add("Bearer synthetic-session-only".equals(exchange.getRequestHeaders().getFirst("Authorization")));
            requests.add(json.readTree(exchange.getRequestBody()));
            int n = count.incrementAndGet();
            String message = n == 1 ? "{\"role\":\"assistant\",\"tool_calls\":[{\"id\":\"call-1\",\"type\":\"function\",\"function\":{\"name\":\"findEntities\",\"arguments\":\"{\\\"query\\\":\\\"Shared\\\"}\"}}]}"
                    : "{\"role\":\"assistant\",\"content\":\"Found https://example.org/Shared\"}";
            byte[] body = ("{\"id\":\"test-response\",\"object\":\"chat.completion\",\"model\":\"local-test-model\",\"choices\":[{\"index\":0,\"message\":"
                    + message + ",\"finish_reason\":\"" + (n == 1 ? "tool_calls" : "stop") + "\"}],\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1,\"total_tokens\":2}}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        try {
            var connection = new ModelConnection(endpoint, "local-test-model", 5, 0.2, null);
            var current = new AtomicBoolean(true);
            try (var conversation = OntologyChatConversation.create(connection, registry, current::get)) {
                assertEquals(0, count.get()); // Building a client/session must not contact it.
                assertTrue(conversation.reply("Find Shared").contains("https://example.org/Shared"));
                assertEquals(2, count.get());
                assertEquals("local-test-model", requests.getFirst().path("model").asText());
                assertEquals(0.2, requests.getFirst().path("temperature").asDouble(), 0.0);
                assertTrue(requests.getFirst().at("/tools/0/function/parameters").isObject());
                assertEquals("object", requests.getFirst().at("/tools/0/function/parameters/type").asText());
                assertTrue(requests.get(1).path("messages").toString().contains("https://example.org/Shared"));
                assertTrue(authorized.stream().noneMatch(Boolean::booleanValue)); // No invented bearer key for local servers.
                current.set(false);
                assertThrows(java.util.concurrent.CancellationException.class, () -> conversation.reply("old context"));
                assertEquals(2, count.get());
            }
            var authenticated = new ModelConnection(endpoint, "local-test-model", 5, null, "synthetic-session-only".toCharArray());
            try (var conversation = OntologyChatConversation.create(authenticated, registry, () -> true)) {
                conversation.reply("hello");
                assertTrue(authorized.getLast());
                assertFalse(requests.getLast().has("temperature"));
            }
            assertTrue(paths.stream().allMatch("/v1/chat/completions"::equals));
        } finally { server.stop(0); }
    }
}
