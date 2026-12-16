package org.protege.ai.kit.chat.agent;

import com.fasterxml.jackson.databind.json.JsonMapper;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.*;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.connection.openai.OpenAiModelClient;
import org.protege.ai.kit.shared.LangChainToolAdapter;

import javax.annotation.Nonnull;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static com.google.common.base.Preconditions.checkNotNull;

public final class OpenAiConversation implements ChatConversation {

    private final OpenAiModelClient client;
    private final OntologyChatSession session;
    private final AtomicBoolean closed;

    private static final JsonMapper mapper = ToolJsonConfiguration.createJsonMapper();

    private OpenAiConversation(@Nonnull OpenAiModelClient client,
                               @Nonnull OntologyChatSession session,
                               @Nonnull AtomicBoolean closed) {
        this.client = checkNotNull(client);
        this.session = checkNotNull(session);
        this.closed = checkNotNull(closed);
    }

    public static OpenAiConversation create(@Nonnull ModelConnection connection,
                                            @Nonnull ToolRegistry registry,
                                            @Nonnull BooleanSupplier currentContext) {
        var client = new OpenAiModelClient(connection);
        return create(client, registry, currentContext);
    }

    static OpenAiConversation create(OpenAiModelClient client, ToolRegistry registry, BooleanSupplier currentContext) {
        Objects.requireNonNull(client);
        var closed = new AtomicBoolean();
        OntologyChatSession session = null;
        try {
            if (client.isClosed()) {
                throw new IllegalStateException("Model client is closed");
            }
            Objects.requireNonNull(currentContext, "Context guard must not be null");
            BooleanSupplier current = () -> !closed.get() && currentContext.getAsBoolean();
            var codec = new ToolJsonCodec(mapper.reader(), mapper.writer());
            var inputProcessor = new AgentToolInputProcessor(codec) ;
            var toolAdapter = new LangChainToolAdapter(
                    new AgentToolInputContractFactory(mapper),
                    new AgentToolExecutor(inputProcessor));
            var tools = toolAdapter.adapt(registry);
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
    public String reply(String message) {
        return session.reply(message);
    }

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
