package org.protege.ai.chat.agent;

import org.protege.ai.api.ToolRegistry;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Owns only the transport/model/session it creates from an explicit immutable configuration. */
public final class OpenAiConversation implements ChatConversation {
    private final OpenAiModelClient client;
    private final OntologyChatSession session;
    private final AtomicBoolean closed = new AtomicBoolean();

    public OpenAiConversation(ModelConnection connection, ToolRegistry registry, BooleanSupplier currentContext) {
        client = new OpenAiModelClient(connection);
        try {
            session = new OntologyChatSession(client.model(), registry, () -> !closed.get() && currentContext.getAsBoolean());
        } catch (RuntimeException | Error e) {
            client.close();
            throw e;
        }
    }

    @Override public String reply(String message) { return session.reply(message); }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        session.close();
        client.close();
    }
}
