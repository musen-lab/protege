package org.protege.ai.chat.agent;

import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.protege.ai.api.ToolRegistry;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Owns only the transport/model/session it creates from an explicit immutable configuration. */
public final class OpenAiConversation implements ChatConversation {
    private final JdkHttpClient transport;
    private final OntologyChatSession session;
    private final AtomicBoolean closed = new AtomicBoolean();

    public OpenAiConversation(ModelConnection connection, ToolRegistry registry, BooleanSupplier currentContext) {
        transport = JdkHttpClient.builder().connectTimeout(connection.timeout()).readTimeout(connection.timeout()).build();
        try {
            var transportBuilder = new JdkHttpClientBuilder() {
                @Override public JdkHttpClient build() { return transport; }
            };
            var model = OpenAiChatModel.builder().baseUrl(connection.baseUrl()).modelName(connection.model())
                    .apiKey(connection.apiKey()).timeout(connection.timeout()).temperature(connection.temperature())
                    .maxRetries(0).logRequests(false).logResponses(false).httpClientBuilder(transportBuilder).build();
            session = new OntologyChatSession(model, registry, () -> !closed.get() && currentContext.getAsBoolean());
        } catch (RuntimeException | Error e) {
            closeTransport();
            throw e;
        }
    }

    @Override public String reply(String message) { return session.reply(message); }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        session.close();
        closeTransport();
    }

    private void closeTransport() {
        // JDK close can await an interrupted/timed-out request; never block Swing disposal on it.
        Thread.ofVirtual().name("protege-chat-http-close").start(() -> {
            try { transport.close(); } catch (Exception ignored) { /* No transport details or credentials in logs. */ }
        });
    }
}
