package org.protege.ai.kit.chat.agent;

import com.google.common.collect.ImmutableMap;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.tool.ToolExecutor;
import dev.langchain4j.service.tool.ToolArgumentsErrorHandler;
import dev.langchain4j.service.tool.ToolExecutionErrorHandler;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ErrorCode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

public final class OntologyChatSession implements AutoCloseable {

    public interface Assistant {
        String chat(String message);
    }

    private final MessageWindowChatMemory memory;
    private final Assistant assistant;
    private final BooleanSupplier currentContext;
    private volatile boolean closed;

    /** Tool executor values must be nonnull; callers are responsible for this precondition. */
    public OntologyChatSession(ChatModel model, Map<ToolSpecification, ToolExecutor> tools, BooleanSupplier currentContext) {
        Objects.requireNonNull(model, "Chat model must not be null");
        Objects.requireNonNull(tools, "Tool bindings must not be null");
        this.currentContext = Objects.requireNonNull(currentContext, "Context guard must not be null");
        this.memory = MessageWindowChatMemory.withMaxMessages(40);
        this.assistant = AiServices.builder(Assistant.class)
                .chatModel(guardedModel(model))
                .chatMemory(memory)
                .systemMessage(systemPrompt())
                .tools(guardedTools(tools))
                .toolArgumentsErrorHandler(ToolArgumentsErrorHandler.failInvocation())
                .toolExecutionErrorHandler(ToolExecutionErrorHandler.failInvocationUnlessVisibleToLlm())
                .maxToolCallingRoundTrips(8)
                .hallucinatedToolNameStrategy(request -> ToolExecutionResultMessage.from(
                        request, AgentToolResult.failed(ErrorCode.NOT_FOUND.name(), "The requested tool is unknown").asText()))
                .build();
    }

    private ChatModel guardedModel(ChatModel model) {
        return new ChatModel() {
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
    }

    private Map<ToolSpecification, ToolExecutor> guardedTools(Map<ToolSpecification, ToolExecutor> tools) {
        var guarded = new LinkedHashMap<ToolSpecification, ToolExecutor>();
        tools.forEach((specification, executor) -> {
            guarded.put(specification, (request, memoryId) -> {
                checkCurrent();
                var result = executor.execute(request, memoryId);
                checkCurrent();
                return result;
            });
        });
        return ImmutableMap.copyOf(guarded);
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

    @Override
    public void close() {
        closed = true;
        memory.clear();
    }
}
