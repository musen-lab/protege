package org.protege.ai.kit.chat.agent;

import org.protege.ai.api.ToolRegistry;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.connection.openai.OpenAiModelClient;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class OpenAiConversation implements ChatConversation {

    private final OpenAiModelClient client;
    private final OntologyChatSession session;
    private final AtomicBoolean closed;

    private OpenAiConversation(OpenAiModelClient client, OntologyChatSession session, AtomicBoolean closed) {
        this.client = Objects.requireNonNull(client);
        this.session = Objects.requireNonNull(session);
        this.closed = Objects.requireNonNull(closed);
    }

    public static OpenAiConversation create(ModelConnection connection, ToolRegistry registry, BooleanSupplier currentContext) {
        Objects.requireNonNull(currentContext, "Context guard must not be null");
        return create(new OpenAiModelClient(Objects.requireNonNull(connection)), registry, currentContext);
    }

    static OpenAiConversation create(OpenAiModelClient client, ToolRegistry registry, BooleanSupplier currentContext) {
        Objects.requireNonNull(client);
        var closed = new AtomicBoolean();
        OntologyChatSession session = null;
        try {
            if (client.isClosed()) throw new IllegalStateException("Model client is closed");
            Objects.requireNonNull(currentContext, "Context guard must not be null");
            BooleanSupplier current = () -> !closed.get() && currentContext.getAsBoolean();
            var json = ToolJsonConfiguration.createJsonMapper();
            var codec = new ToolJsonCodec(json.reader(), json.writer());
            var tools = new LangChainToolAdapter(registry, new AgentToolInputContractFactory(json),
                    new AgentToolInputProcessor(codec), codec, json, current).adapt();
            session = new OntologyChatSession(client.model(), tools, current);
            return new OpenAiConversation(client, session, closed);
        } catch (RuntimeException | Error e) {
            closed.set(true);
            if (session != null) {
                try {
                    session.close();
                } catch (RuntimeException | Error cleanup) {
                    e.addSuppressed(cleanup);
                }
            }
            client.close();
            throw e;
        }
    }

    @Override
    public String reply(String message) { return session.reply(message); }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try {
            session.close();
        } finally {
            client.close();
        }
    }
}
