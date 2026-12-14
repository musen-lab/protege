package org.protege.ai.chat.agent;

import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Owns only the transport/model/session it creates from an explicit immutable configuration. */
public final class OpenAiConversation implements ChatConversation {
    private final OpenAiModelClient client;
    private final OntologyChatSession session;
    private final AtomicBoolean closed = new AtomicBoolean();

    public OpenAiConversation(ModelConnection connection, ToolRegistry registry, BooleanSupplier currentContext) {
        Objects.requireNonNull(currentContext, "Context guard must not be null");
        client = new OpenAiModelClient(connection);
        try {
            BooleanSupplier current = () -> !closed.get() && currentContext.getAsBoolean();
            var json = ToolJsonConfiguration.createJsonMapper();
            var codec = new ToolJsonCodec(json.reader(), json.writer());
            var tools = new LangChainToolAdapter(registry, new AgentToolInputContractFactory(json),
                    new AgentToolInputProcessor(codec), codec, json, current).adapt();
            session = new OntologyChatSession(client.model(), tools, current);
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
