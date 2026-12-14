package org.protege.ai.chat.agent;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.tool.ToolExecutor;
import org.junit.Test;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ErrorCode;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.junit.Assert.*;

/** Real AI Services orchestration with custom prepared bindings and no registry/ontology fixture. */
public class InjectedToolsSessionTest {
    private static ToolSpecification specification(String name) {
        return ToolSpecification.fromJson("{\"name\":\"" + name + "\",\"description\":\"Injected test tool\",\"parameters\":{\"type\":\"object\",\"properties\":{}}}");
    }
    private static AiMessage call(String name) {
        return AiMessage.from(ToolExecutionRequest.builder().id("call-" + name).name(name).arguments("{}").build());
    }
    private static ToolExecutionResultMessage result(ChatRequest request) {
        return request.messages().stream().filter(ToolExecutionResultMessage.class::isInstance)
                .map(ToolExecutionResultMessage.class::cast).reduce((left, right) -> right).orElseThrow();
    }

    @Test public void usesInjectedExecutorsAndOrderedSnapshotDespiteCallerMapReplacement() throws Exception {
        var custom = specification("customTool"); var other = specification("otherTool"); var added = specification("addedLater");
        var executions = new AtomicInteger(); var unwanted = new AtomicInteger();
        var bindings = new LinkedHashMap<ToolSpecification, ToolExecutor>();
        bindings.put(custom, (request, memory) -> { executions.incrementAndGet(); assertEquals("{}", request.arguments()); return "custom-result"; });
        bindings.put(other, (request, memory) -> { unwanted.incrementAndGet(); return "other-result"; });
        var model = new ScriptedModel();
        model.steps.add(request -> {
            assertEquals(List.of("customTool", "otherTool"), request.parameters().toolSpecifications().stream().map(ToolSpecification::name).toList());
            return call("customTool");
        });
        model.steps.add(request -> { assertEquals("custom-result", result(request).text()); return AiMessage.from("injected result"); });
        model.steps.add(request -> call("addedLater"));
        model.steps.add(request -> {
            var json = ToolJsonConfiguration.createJsonMapper();
            var codec = new ToolJsonCodec(json.reader(), json.writer());
            String expected = codec.serialize(AgentToolResult.failed(ErrorCode.NOT_FOUND.name(), "The requested tool is unknown."));
            try { assertEquals(json.readTree(expected), json.readTree(result(request).text())); }
            catch (Exception e) { throw new AssertionError(e); }
            return AiMessage.from("Not registered in this session");
        });
        try (var session = new OntologyChatSession(model, bindings, () -> true)) {
            bindings.clear();
            bindings.put(custom, (request, memory) -> { unwanted.incrementAndGet(); return "replacement"; });
            bindings.put(added, (request, memory) -> { unwanted.incrementAndGet(); return "late"; });
            assertEquals("injected result", session.reply("Use the injected tool"));
            assertEquals("Not registered in this session", session.reply("Use the newly added name"));
        }
        assertEquals(1, executions.get()); assertEquals(0, unwanted.get()); assertEquals(4, model.requests.size());
    }

    @Test public void rejectsNullBindingsEntriesModelAndGuardBeforeAnyModelInvocation() {
        var model = new ScriptedModel(); var tool = specification("customTool");
        assertThrows(NullPointerException.class, () -> new OntologyChatSession(model, null, () -> true));
        assertThrows(NullPointerException.class, () -> new OntologyChatSession(null, Map.of(), () -> true));
        assertThrows(NullPointerException.class, () -> new OntologyChatSession(model, Map.of(), null));
        var nullKey = new LinkedHashMap<ToolSpecification, ToolExecutor>(); nullKey.put(null, (request, memory) -> "unused");
        var nullExecutor = new LinkedHashMap<ToolSpecification, ToolExecutor>(); nullExecutor.put(tool, null);
        assertThrows(NullPointerException.class, () -> new OntologyChatSession(model, nullKey, () -> true));
        assertThrows(IllegalArgumentException.class, () -> new OntologyChatSession(model, nullExecutor, () -> true));
        assertTrue(model.requests.isEmpty());
    }

    @Test public void contextAndClosureStillGuardModelResponsesAndInjectedToolCalls() {
        var current = new AtomicBoolean(true); var executions = new AtomicInteger();
        var model = new ScriptedModel();
        model.steps.add(request -> { current.set(false); return call("customTool"); });
        Map<ToolSpecification, ToolExecutor> bindings = Map.of(specification("customTool"),
                (request, memory) -> { executions.incrementAndGet(); return "must not execute"; });
        var session = new OntologyChatSession(model, bindings, current::get);
        try { assertThrows(CancellationException.class, () -> session.reply("old context")); }
        finally { session.close(); }
        current.set(true);
        assertThrows(CancellationException.class, () -> session.reply("closed"));
        assertEquals(0, executions.get()); assertEquals(1, model.requests.size());
    }

    @Test public void contextChangeOrClosureDuringAnInjectedExecutorStopsRemainingToolsAndModelCalls() {
        for (boolean closeSession : List.of(false, true)) {
            var current = new AtomicBoolean(true); var secondCalls = new AtomicInteger();
            var session = new AtomicReference<OntologyChatSession>();
            var first = specification("firstTool"); var second = specification("secondTool");
            var bindings = new LinkedHashMap<ToolSpecification, ToolExecutor>();
            bindings.put(first, (request, memory) -> {
                if (closeSession) session.get().close(); else current.set(false);
                return "stale output";
            });
            bindings.put(second, (request, memory) -> { secondCalls.incrementAndGet(); return "must not run"; });
            var model = new ScriptedModel();
            model.steps.add(request -> AiMessage.from(
                    ToolExecutionRequest.builder().id("first").name("firstTool").arguments("{}").build(),
                    ToolExecutionRequest.builder().id("second").name("secondTool").arguments("{}").build()));
            session.set(new OntologyChatSession(model, bindings, current::get));
            try { assertThrows(CancellationException.class, () -> session.get().reply("tools")); }
            finally { session.get().close(); }
            assertEquals(0, secondCalls.get()); assertEquals(1, model.requests.size());
        }
    }

    private static final class ScriptedModel implements ChatModel {
        final ArrayDeque<Function<ChatRequest, AiMessage>> steps = new ArrayDeque<>();
        final List<ChatRequest> requests = new ArrayList<>();
        @Override public ChatResponse doChat(ChatRequest request) {
            requests.add(request);
            var step = steps.poll();
            if (step == null) throw new AssertionError("Unexpected model call");
            return ChatResponse.builder().aiMessage(step.apply(request)).build();
        }
    }
}
