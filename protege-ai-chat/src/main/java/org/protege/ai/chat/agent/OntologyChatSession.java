package org.protege.ai.chat.agent;

import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.AiServices;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ErrorCode;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** One bounded-memory conversation; owns no registry/model/editor resources. */
public final class OntologyChatSession implements ChatConversation {
    public interface Assistant {
        String chat(String message);
    }

    private final MessageWindowChatMemory memory;
    private final Assistant assistant;
    private final BooleanSupplier currentContext;
    private volatile boolean closed;

    public OntologyChatSession(ChatModel model, ToolRegistry registry, BooleanSupplier currentContext) {
        Objects.requireNonNull(model, "Chat model must not be null");
        this.currentContext = Objects.requireNonNull(currentContext, "Context guard must not be null");
        var json = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(json.reader(), json.writer());
        var tools = new LangChainToolAdapter(registry, new AgentToolInputContractFactory(json),
                new AgentToolInputProcessor(codec), codec, json, this::isCurrent).adapt();
        this.memory = MessageWindowChatMemory.withMaxMessages(40);
        ChatModel guarded = new ChatModel() {
            @Override public ChatRequestParameters defaultRequestParameters() { return model.defaultRequestParameters(); }
            @Override public ModelProvider provider() { return model.provider(); }
            @Override public Set<Capability> supportedCapabilities() { return model.supportedCapabilities(); }
            @Override public ChatResponse doChat(ChatRequest request) {
                checkCurrent();
                var response = model.chat(request);
                checkCurrent();
                return response;
            }
        };
        this.assistant = AiServices.builder(Assistant.class)
                .chatModel(guarded)
                .chatMemory(memory)
                .systemMessage(systemPrompt())
                .tools(tools)
                .maxToolCallingRoundTrips(8)
                .hallucinatedToolNameStrategy(request -> ToolExecutionResultMessage.from(request,
                        codec.serialize(AgentToolResult.failed(ErrorCode.NOT_FOUND.name(), "The tool is not registered."))))
                .build();
    }

    public synchronized String reply(String message) {
        if (message == null || message.isBlank()) throw new IllegalArgumentException("Enter a message.");
        checkCurrent();
        return assistant.chat(message);
    }

    private boolean isCurrent() {
        return !closed && currentContext.getAsBoolean();
    }

    private void checkCurrent() {
        if (Thread.currentThread().isInterrupted() || !isCurrent()) {
            throw new CancellationException("The conversation context changed.");
        }
    }

    private static String systemPrompt() {
        try (var stream = OntologyChatSession.class.getResourceAsStream("ontology-assistant.txt")) {
            if (stream == null) throw new IllegalStateException("Ontology chat instructions are missing.");
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Ontology chat instructions could not be loaded.", e);
        }
    }

    @Override public void close() {
        closed = true;
        memory.clear();
    }
}
