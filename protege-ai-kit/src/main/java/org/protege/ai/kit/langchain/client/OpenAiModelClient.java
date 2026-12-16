package org.protege.ai.kit.langchain.client;

import org.protege.ai.kit.model.ModelConnection;

import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;

import java.util.concurrent.atomic.AtomicBoolean;

public final class OpenAiModelClient implements ModelClient {

    private final JdkHttpClient transport;
    private final ChatModel model;
    private final AtomicBoolean closed = new AtomicBoolean();

    public OpenAiModelClient(ModelConnection connection) {
        transport = JdkHttpClient.builder().connectTimeout(connection.timeout()).readTimeout(connection.timeout()).build();
        try {
            var transportBuilder = new JdkHttpClientBuilder() {
                @Override public JdkHttpClient build() { return transport; }
            };
            model = OpenAiChatModel.builder()
                        .baseUrl(connection.baseUrl())
                        .modelName(connection.model())
                        .apiKey(connection.apiKey())
                        .timeout(connection.timeout())
                        .temperature(connection.temperature())
                        .maxRetries(0)
                        .logRequests(false)
                        .logResponses(false)
                        .httpClientBuilder(transportBuilder)
                        .build();
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        }
    }

    @Override
    public ChatModel model() {
        return model;
    }

    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("protege-chat-http-close").start(() -> {
            try {
                transport.close();
            } catch (Exception ignored){
                /* Never log transport/credential details. */
            }
        });
    }
}
