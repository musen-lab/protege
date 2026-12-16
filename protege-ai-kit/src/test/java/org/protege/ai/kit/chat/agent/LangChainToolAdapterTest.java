package org.protege.ai.kit.chat.agent;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.AgentToolExecutor;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.ai.kit.langchain.adapter.LangChainToolAdapter;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Prepared executors also work outside chat; dispatch and cancellation belong to their caller. */
public class LangChainToolAdapterTest {
    public record Input(String value) {}

    private static final class TestTool implements AgentTool<Input> {
        final AtomicInteger calls = new AtomicInteger();
        @Override public String getName() { return "echo"; }
        @Override public String getDescription() { return "Echo a value"; }
        @Override public Class<Input> getInputType() { return Input.class; }
        @Override public String execute(Input input) throws AgentToolException {
            calls.incrementAndGet();
            if (input.value().equals("fail")) throw new AgentToolException("TEST_FAILURE", "Safe tool failure");
            return "{\"echo\":\"" + input.value() + "\"}";
        }
    }

    private static ToolExecutionRequest request(String name, String arguments) {
        return ToolExecutionRequest.builder().id("test").name(name).arguments(arguments).build();
    }

    @Test public void capturesConcreteToolAndContractWithoutExecutionTimeRegistryAccessOrNameRevalidation() {
        var original = new TestTool(); var replacement = new TestTool();
        var entry = new AtomicReference<AgentTool<?>>(original);
        var lists = new AtomicInteger(); var finds = new AtomicInteger();
        var registry = mock(ToolRegistry.class);
        when(registry.listTools()).thenAnswer(ignored -> { lists.incrementAndGet(); return List.of("echo"); });
        when(registry.findTool("echo")).thenAnswer(ignored -> { finds.incrementAndGet(); return Optional.ofNullable(entry.get()); });
        var json = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(json.reader(), json.writer());
        var adapter = new LangChainToolAdapter(new AgentToolInputContractFactory(json),
                new AgentToolExecutor(new AgentToolInputProcessor(codec)));
        var captured = adapter.adapt(registry);
        assertThrows(UnsupportedOperationException.class, captured::clear);
        assertEquals(1, lists.get()); assertEquals(1, finds.get());
        var executor = captured.values().iterator().next();
        entry.set(null);
        assertEquals(AgentToolResult.success("{\"echo\":\"removed\"}").asText(), executor.execute(request("echo", "{\"value\":\"removed\"}"), null));
        entry.set(replacement);
        assertEquals(AgentToolResult.success("{\"echo\":\"replaced\"}").asText(), executor.execute(request("echo", "{\"value\":\"replaced\"}"), null));
        // A prepared executor is bound, not a dispatcher; AI Services handles unknown names in chat.
        assertEquals(AgentToolResult.success("{\"echo\":\"bound\"}").asText(), executor.execute(request("anotherName", "{\"value\":\"bound\"}"), null));
        assertEquals(3, original.calls.get()); assertEquals(0, replacement.calls.get());
        assertEquals(1, lists.get()); assertEquals(1, finds.get());
        adapter.adapt(registry).values().iterator().next().execute(request("echo", "{\"value\":\"new snapshot\"}"), null);
        assertEquals(1, replacement.calls.get()); assertEquals(2, lists.get()); assertEquals(2, finds.get());
    }

    @Test public void realAiServicesReceivesTheSharedFailureTextAndThenContinuesNormally() {
        var tool = new TestTool(); var registry = mock(ToolRegistry.class);
        when(registry.listTools()).thenReturn(List.of("echo"));
        when(registry.findTool("echo")).thenReturn(Optional.of(tool));
        var json = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(json.reader(), json.writer());
        var bindings = new LangChainToolAdapter(new AgentToolInputContractFactory(json),
                new AgentToolExecutor(new AgentToolInputProcessor(codec))).adapt(registry);
        var calls = new AtomicInteger();
        ChatModel model = new ChatModel() {
            @Override public ChatResponse doChat(ChatRequest request) {
                if (calls.incrementAndGet() == 1) {
                    return ChatResponse.builder().aiMessage(AiMessage.from(request("echo", "{\"value\":\"fail\"}"))).build();
                }
                assertEquals(2, calls.get());
                var result = request.messages().stream().filter(ToolExecutionResultMessage.class::isInstance)
                        .map(ToolExecutionResultMessage.class::cast).findFirst().orElseThrow();
                assertEquals(AgentToolResult.failed("TEST_FAILURE", "Safe tool failure").asText(), result.text());
                return ChatResponse.builder().aiMessage(AiMessage.from("The tool reported a safe failure")).build();
            }
        };
        try (var session = new OntologyChatSession(model, bindings, () -> true)) {
            assertEquals("The tool reported a safe failure", session.reply("fail safely"));
        }
        assertEquals(2, calls.get()); assertEquals(1, tool.calls.get());
        verify(registry, times(1)).findTool("echo"); verify(registry, times(1)).listTools();
    }

    @Test public void rendersSuccessAndCoreFailuresAsTextWithoutBypassingValidation() {
        var tool = new TestTool(); var registry = mock(ToolRegistry.class);
        when(registry.listTools()).thenReturn(List.of("echo"));
        when(registry.findTool("echo")).thenReturn(Optional.of(tool));
        var json = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(json.reader(), json.writer());
        var executor = new LangChainToolAdapter(new AgentToolInputContractFactory(json),
                new AgentToolExecutor(new AgentToolInputProcessor(codec))).adapt(registry).values().iterator().next();
        assertEquals(AgentToolResult.success("{\"echo\":\"ok\"}").asText(), executor.execute(request("echo", "{\"value\":\"ok\"}"), null));
        assertEquals(AgentToolResult.failed("TEST_FAILURE", "Safe tool failure").asText(),
                executor.execute(request("echo", "{\"value\":\"fail\"}"), null));
        for (String invalid : new String[]{null, "null", "[]", "{\"value\":42}", "not JSON"}) {
            var result = executor.execute(request("echo", invalid), null);
            assertTrue(result, result.startsWith("status: INVALID_ARGUMENTS\nmessage:\n"));
        }
        assertEquals("Only valid inputs reach the concrete tool", 2, tool.calls.get());
    }
}
