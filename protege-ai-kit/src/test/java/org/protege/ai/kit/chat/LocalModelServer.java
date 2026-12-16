package org.protege.ai.kit.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import org.protege.ai.core.ToolJsonConfiguration;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.*;

/** Loopback fixture only. Records safe header comparisons, never real credentials or ontology data. */
public final class LocalModelServer implements AutoCloseable {
    public static final String SYNTHETIC_KEY = "synthetic-draft-key";
    public record Request(JsonNode json, String path, boolean hasAuthorization, boolean draftKeyMatches) {}
    public final List<Request> requests = new CopyOnWriteArrayList<>();
    public final BlockingQueue<Request> received = new LinkedBlockingQueue<>();
    public volatile int status = 200;
    public volatile String text = "REMOTE-SENSITIVE-RESPONSE";
    public volatile CountDownLatch gate = new CountDownLatch(0);
    private final List<CountDownLatch> gates = new CopyOnWriteArrayList<>();
    private final HttpServer server;
    private final ExecutorService worker = Executors.newCachedThreadPool(task -> {
        var thread = new Thread(task, "local-model-fixture"); thread.setDaemon(true); return thread;
    });

    public LocalModelServer() throws Exception {
        var json = ToolJsonConfiguration.createJsonMapper();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(worker);
        server.createContext("/", exchange -> {
            int code = status; String responseText = text; CountDownLatch release = gate; gates.add(release);
            var request = new Request(json.readTree(exchange.getRequestBody()), exchange.getRequestURI().getRawPath(),
                    exchange.getRequestHeaders().getFirst("Authorization") != null,
                    ("Bearer " + SYNTHETIC_KEY).equals(exchange.getRequestHeaders().getFirst("Authorization")));
            requests.add(request); received.offer(request);
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            var body = json.createObjectNode();
            if (code >= 400) body.putObject("error").put("message", responseText);
            else {
                body.put("id", "local-model").put("object", "chat.completion").put("model", request.json().path("model").asText());
                var choice = body.putArray("choices").addObject().put("index", 0).put("finish_reason", "stop");
                choice.putObject("message").put("role", "assistant").put("content", responseText);
            }
            byte[] bytes = json.writeValueAsBytes(body);
            try {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(code, bytes.length);
                try (var output = exchange.getResponseBody()) { output.write(bytes); }
            } finally { exchange.close(); }
        });
        server.start();
    }

    public String origin() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    @Override public void close() { gates.forEach(CountDownLatch::countDown); gate.countDown(); server.stop(0); worker.shutdownNow(); }
}
