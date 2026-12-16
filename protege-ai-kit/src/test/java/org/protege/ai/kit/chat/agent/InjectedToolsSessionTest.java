package org.protege.ai.kit.chat.agent;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.tool.ToolExecutor;
import org.junit.Test;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ErrorCode;
import org.protege.ai.kit.ui.chat.ChatController;

import javax.swing.SwingUtilities;
import java.time.Duration;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
            String expected = AgentToolResult.failed(ErrorCode.NOT_FOUND.name(), "The requested tool is unknown").asText();
            assertEquals(expected, result(request).text());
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

    @Test public void rejectsNullBindingsKeysModelAndGuardBeforeAnyModelInvocation() {
        var model = new ScriptedModel();
        assertThrows(NullPointerException.class, () -> new OntologyChatSession(model, null, () -> true));
        assertThrows(NullPointerException.class, () -> new OntologyChatSession(null, Map.of(), () -> true));
        assertThrows(NullPointerException.class, () -> new OntologyChatSession(model, Map.of(), null));
        var nullKey = new LinkedHashMap<ToolSpecification, ToolExecutor>(); nullKey.put(null, (request, memory) -> "unused");
        assertThrows(NullPointerException.class, () -> new OntologyChatSession(model, nullKey, () -> true));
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

    @Test public void rechecksContextAtExecutorEntryAfterTheModelResponseWasAccepted() {
        var current = new AtomicBoolean(true); var checks = new AtomicInteger(); var executions = new AtomicInteger();
        var model = new ScriptedModel();
        model.steps.add(request -> call("customTool"));
        try (var session = new OntologyChatSession(model, Map.of(specification("customTool"),
                (request, memory) -> { executions.incrementAndGet(); return "stale"; }), () -> {
                    boolean valid = current.get();
                    // reply, before model, after model: expire immediately after accepting the response.
                    if (checks.incrementAndGet() == 3) current.set(false);
                    return valid;
                })) {
            assertThrows(CancellationException.class, () -> session.reply("old ontology"));
        }
        assertEquals(0, executions.get()); assertEquals(1, model.requests.size());
    }

    @Test public void interruptedModelResponsesAndToolCompletionsNeverReachTheNextModelOrCaller() {
        for (boolean duringTool : List.of(false, true)) {
            var executions = new AtomicInteger(); var model = new ScriptedModel();
            model.steps.add(request -> {
                if (!duringTool) Thread.currentThread().interrupt();
                return call("customTool");
            });
            try (var session = new OntologyChatSession(model, Map.of(specification("customTool"),
                    (request, memory) -> { executions.incrementAndGet(); Thread.currentThread().interrupt(); return "stale"; }), () -> true)) {
                assertThrows(CancellationException.class, () -> session.reply("interrupt"));
                assertTrue(Thread.currentThread().isInterrupted());
            } finally { Thread.interrupted(); }
            assertEquals(duringTool ? 1 : 0, executions.get()); assertEquals(1, model.requests.size());
        }
    }

    @Test public void invalidContextOrClosedSessionRejectsPlainModelTextAndAllLaterRequests() {
        for (boolean close : List.of(false, true)) {
            var current = new AtomicBoolean(true); var model = new ScriptedModel();
            var session = new AtomicReference<OntologyChatSession>();
            model.steps.add(request -> {
                if (close) session.get().close(); else current.set(false);
                return AiMessage.from("stale final answer");
            });
            session.set(new OntologyChatSession(model, Map.of(), current::get));
            try {
                assertThrows(CancellationException.class, () -> session.get().reply("first"));
                assertThrows(CancellationException.class, () -> session.get().reply("later"));
            } finally { session.get().close(); }
            assertEquals(1, model.requests.size());
        }
    }

    @Test public void delegatesDefaultModelParametersThroughEveryToolRoundTrip() {
        var requests = new ArrayList<ChatRequest>();
        ChatModel model = new ChatModel() {
            @Override public ChatRequestParameters defaultRequestParameters() {
                return ChatRequestParameters.builder().modelName("scripted-model").temperature(0.3).maxOutputTokens(123).build();
            }
            @Override public ChatResponse doChat(ChatRequest request) {
                requests.add(request);
                assertEquals("scripted-model", request.parameters().modelName());
                assertEquals(0.3, request.parameters().temperature(), 0.0);
                assertEquals(Integer.valueOf(123), request.parameters().maxOutputTokens());
                return ChatResponse.builder().aiMessage(requests.size() == 1 ? call("customTool") : AiMessage.from("done")).build();
            }
        };
        try (var session = new OntologyChatSession(model, Map.of(specification("customTool"), (request, memory) -> "ok"), () -> true)) {
            assertEquals("done", session.reply("defaults"));
        }
        assertEquals(2, requests.size());
    }

    @Test public void realBackgroundAiServicesStopsAfterResetOntologyInvalidationOrCloseDuringFirstTool() throws Exception {
        for (String invalidation : List.of("reset", "ontology", "close")) {
            var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var finished = new CountDownLatch(1);
            var fresh = new CountDownLatch(1); var sessions = new AtomicInteger(); var secondCalls = new AtomicInteger();
            var ontologyCurrent = new AtomicBoolean(true);
            var models = new CopyOnWriteArrayList<ScriptedModel>();
            var updates = new CopyOnWriteArrayList<ChatController.Update>();
            var controller = new ChatController(guard -> {
                var model = new ScriptedModel(); models.add(model);
                if (sessions.incrementAndGet() == 1) {
                    model.steps.add(request -> AiMessage.from(
                            ToolExecutionRequest.builder().id("first").name("firstTool").arguments("{}").build(),
                            ToolExecutionRequest.builder().id("second").name("secondTool").arguments("{}").build()));
                    var bindings = new LinkedHashMap<ToolSpecification, ToolExecutor>();
                    bindings.put(specification("firstTool"), (request, memory) -> {
                        assertFalse(SwingUtilities.isEventDispatchThread()); entered.countDown();
                        // Simulate an operation that finishes despite cancellation/interruption.
                        boolean released = false;
                        while (!released) {
                            try { released = release.await(5, TimeUnit.SECONDS); if (!released) throw new AssertionError("Tool release timed out"); }
                            catch (InterruptedException ignored) { /* A real operation may not stop immediately. */ }
                        }
                        return "stale tool output";
                    });
                    bindings.put(specification("secondTool"), (request, memory) -> { secondCalls.incrementAndGet(); return "must not run"; });
                    var session = new OntologyChatSession(model, bindings, () -> guard.getAsBoolean() && ontologyCurrent.get());
                    return new ChatConversation() {
                        @Override public String reply(String message) { try { return session.reply(message); } finally { finished.countDown(); } }
                        @Override public void close() { session.close(); }
                    };
                }
                model.steps.add(request -> AiMessage.from("fresh"));
                var session = new OntologyChatSession(model, Map.of(), guard);
                return new ChatConversation() {
                    @Override public String reply(String message) { return session.reply(message); }
                    @Override public void close() { session.close(); }
                };
            }, update -> {
                assertTrue(SwingUtilities.isEventDispatchThread()); updates.add(update);
                if (update.kind() == ChatController.Kind.ASSISTANT && update.text().equals("fresh")) fresh.countDown();
            }, SwingUtilities::invokeLater, Duration.ofSeconds(15));
            try {
                SwingUtilities.invokeAndWait(() -> assertTrue(controller.send("old")));
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                SwingUtilities.invokeAndWait(() -> {
                    if (invalidation.equals("close")) controller.close();
                    else {
                        if (invalidation.equals("ontology")) ontologyCurrent.set(false);
                        controller.reset(invalidation);
                        assertTrue(controller.send("new"));
                    }
                });
                release.countDown(); assertTrue(finished.await(5, TimeUnit.SECONDS));
                if (!invalidation.equals("close")) assertTrue(fresh.await(5, TimeUnit.SECONDS));
                SwingUtilities.invokeAndWait(() -> {});
                assertEquals(0, secondCalls.get()); assertEquals(1, models.getFirst().requests.size());
                assertFalse(updates.stream().anyMatch(update -> update.kind() == ChatController.Kind.ASSISTANT && !update.text().equals("fresh")));
                assertEquals(invalidation.equals("close") ? 1 : 2, sessions.get());
            } finally { release.countDown(); SwingUtilities.invokeAndWait(controller::close); }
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
