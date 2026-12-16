package org.protege.ai.kit.chat.agent;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.exception.ToolArgumentsException;
import dev.langchain4j.exception.ToolErrorVisibleToLlm;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.tool.ToolExecutor;
import org.junit.Test;
import org.protege.ai.api.*;
import org.protege.ai.core.*;
import org.protege.ai.kit.langchain.adapter.LangChainToolAdapter;
import org.protege.ai.kit.ui.chat.ChatController;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.Assert.*;

/** Real session/adapter/error handling with scripted in-memory models; never contacts a provider. */
public class ToolErrorPolicyTest {
    private static final String PRIVATE = "SYNTHETIC-PRIVATE-ERROR-MARKER";
    public record Input(String query) {}

    private static final class Model implements ChatModel {
        final ArrayDeque<Function<ChatRequest, AiMessage>> steps = new ArrayDeque<>();
        final List<ChatRequest> requests = new CopyOnWriteArrayList<>();
        @Override public ChatResponse doChat(ChatRequest request) {
            requests.add(request);
            var step = steps.poll();
            assertNotNull("No unexpected model invocation", step);
            return ChatResponse.builder().aiMessage(step.apply(request)).build();
        }
    }

    private static ToolSpecification specification() {
        return ToolSpecification.fromJson("{\"name\":\"testTool\",\"description\":\"Test tool\",\"parameters\":{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"]}}");
    }
    private static AiMessage call(String arguments) {
        return AiMessage.from(ToolExecutionRequest.builder().id("test-call").name("testTool").arguments(arguments).build());
    }
    private static String lastTool(ChatRequest request) {
        return request.messages().stream().filter(ToolExecutionResultMessage.class::isInstance)
                .map(ToolExecutionResultMessage.class::cast).reduce((a, b) -> b).orElseThrow().text();
    }
    private static void noPrivateText(Model model) {
        assertTrue(model.requests.stream().noneMatch(request -> request.messages().toString().contains(PRIVATE)));
    }
    private static Map<ToolSpecification, ToolExecutor> adapted(AgentTool<Input> tool) {
        var json = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(json.reader(), json.writer());
        ToolRegistry registry = new ToolRegistry() {
            public List<String> listTools() { return List.of(tool.getName()); }
            public Optional<AgentTool<?>> findTool(String name) { return Optional.of(tool); }
        };
        return new LangChainToolAdapter(new AgentToolInputContractFactory(json),
                new AgentToolExecutor(new AgentToolInputProcessor(codec))).adapt(registry);
    }
    private static AgentTool<Input> tool(Function<Input, String> action) {
        return new AgentTool<>() {
            public String getName() { return "testTool"; }
            public String getDescription() { return "Test tool"; }
            public Class<Input> getInputType() { return Input.class; }
            public String execute(Input input) { return action.apply(input); }
        };
    }

    @Test public void constructionWithToolsDoesNotCallModelOrEmitMissingPolicyNotice() {
        var logger = (Logger) LoggerFactory.getLogger("dev.langchain4j.service.ToolErrorHandlingNotice");
        assertTrue("Do not hide the notice by changing logger configuration", logger.isWarnEnabled());
        var appender = new ListAppender<ILoggingEvent>();
        appender.start(); logger.addAppender(appender);
        var model = new Model();
        var executions = new AtomicInteger();
        try (var session = new OntologyChatSession(model, adapted(tool(input -> {
            executions.incrementAndGet(); return "unused";
        })), () -> true)) {
            assertTrue(model.requests.isEmpty());
            assertEquals(0, executions.get());
            assertTrue(appender.list.isEmpty());
        } finally { logger.detachAppender(appender); appender.stop(); }
    }

    @Test public void malformedJsonAndWrongSchemaStillReturnCoreValidationResults() {
        for (String arguments : List.of("{not JSON", "{\"query\":42}")) {
            var executions = new AtomicInteger();
            var model = new Model();
            model.steps.add(request -> call(arguments));
            model.steps.add(request -> {
                assertTrue(lastTool(request).startsWith("status: INVALID_ARGUMENTS\nmessage:\n"));
                return AiMessage.from("correct the arguments");
            });
            try (var session = new OntologyChatSession(model, adapted(tool(input -> {
                executions.incrementAndGet(); return "unused";
            })), () -> true)) {
                assertEquals("correct the arguments", session.reply("use tool"));
            }
            assertEquals(0, executions.get()); assertEquals(2, model.requests.size());
        }
    }

    @Test public void curatedDomainErrorRemainsAnOrdinaryReturnedEnvelope() {
        AgentTool<Input> declaredError = new AgentTool<>() {
            public String getName() { return "testTool"; }
            public String getDescription() { return "Test tool"; }
            public Class<Input> getInputType() { return Input.class; }
            public String execute(Input input) throws AgentToolException {
                throw new AgentToolException(ErrorCode.UNAVAILABLE, "Curated tool-author message");
            }
        };
        var model = new Model();
        model.steps.add(request -> call("{\"query\":\"x\"}"));
        model.steps.add(request -> {
            assertEquals("status: UNAVAILABLE\nmessage:\nCurated tool-author message", lastTool(request));
            return AiMessage.from("known domain failure");
        });
        try (var session = new OntologyChatSession(model, adapted(declaredError), () -> true)) {
            assertEquals("known domain failure", session.reply("use tool"));
        }
    }

    private static void assertFailsClosed(Map<ToolSpecification, ToolExecutor> bindings) {
        var model = new Model();
        model.steps.add(request -> call("{\"query\":\"x\"}"));
        model.steps.add(request -> {
            assertTrue(lastTool(request).contains("failed"));
            assertFalse(lastTool(request).contains(PRIVATE));
            return AiMessage.from("fresh safe output");
        });
        try (var session = new OntologyChatSession(model, bindings, () -> true)) {
            assertThrows(RuntimeException.class, () -> session.reply("use tool"));
            assertEquals("No model continuation during failing turn", 1, model.requests.size());
            assertEquals("fresh safe output", session.reply("follow up"));
            assertEquals(2, model.requests.size());
            noPrivateText(model);
        }
    }

    @Test public void unexpectedToolExceptionsAndNestedCausesDoNotReachModelOrLaterMemory() {
        for (boolean nested : List.of(false, true)) {
            assertFailsClosed(adapted(tool(input -> {
                throw nested ? new IllegalStateException("Generic outer", new IllegalArgumentException(PRIVATE))
                        : new IllegalStateException(PRIVATE);
            })));
        }
    }

    @Test public void genuineSdkArgumentExceptionsFailWithoutForwardingRawText() {
        assertFailsClosed(Map.of(specification(), (request, memory) -> {
            throw new ToolArgumentsException(new IllegalArgumentException(PRIVATE));
        }));
    }

    private static final class VisibleFailure extends RuntimeException implements ToolErrorVisibleToLlm {
        private final String safeMessage;
        VisibleFailure(String safeMessage) {
            super(PRIVATE, new IllegalArgumentException(PRIVATE));
            this.safeMessage = safeMessage;
        }
        public String messageForLlm() { return safeMessage; }
    }

    @Test public void deliberatelyVisibleExceptionsExposeOnlyAuthoredMessage() {
        var model = new Model();
        model.steps.add(request -> call("{\"query\":\"x\"}"));
        model.steps.add(request -> {
            assertEquals("Curated visible failure", lastTool(request));
            return AiMessage.from("safe visible result");
        });
        model.steps.add(request -> {
            assertEquals("Curated visible failure", lastTool(request));
            return AiMessage.from("safe follow up");
        });
        try (var session = new OntologyChatSession(model, Map.of(specification(), (request, memory) -> {
            throw new VisibleFailure("Curated visible failure");
        }), () -> true)) {
            assertEquals("safe visible result", session.reply("use tool"));
            assertEquals("safe follow up", session.reply("follow up"));
            noPrivateText(model);
        }
    }

    @Test public void blankOrNullVisibleMessagesFailClosedWithoutRawFallback() {
        for (String blank : Arrays.asList("", " ", null)) {
            assertFailsClosed(Map.of(specification(), (request, memory) -> { throw new VisibleFailure(blank); }));
        }
    }

    @Test public void controllerPresentsGenericErrorAndCanContinueWithoutPrivateMemory() throws Exception {
        var model = new Model();
        model.steps.add(request -> call("{\"query\":\"x\"}"));
        model.steps.add(request -> {
            assertTrue(lastTool(request).contains("failed"));
            noPrivateText(model);
            return AiMessage.from("fresh safe output");
        });
        var failed = new CountDownLatch(1);
        var answered = new CountDownLatch(1);
        var updates = new CopyOnWriteArrayList<ChatController.Update>();
        var controller = new ChatController(guard -> {
            var session = new OntologyChatSession(model, adapted(tool(input -> { throw new IllegalStateException(PRIVATE); })), guard);
            return new ChatConversation() {
                public String reply(String message) { return session.reply(message); }
                public void close() { session.close(); }
            };
        }, update -> {
            assertTrue(SwingUtilities.isEventDispatchThread()); updates.add(update);
            if (update.kind() == ChatController.Kind.ERROR) failed.countDown();
            if (update.kind() == ChatController.Kind.ASSISTANT) answered.countDown();
        }, SwingUtilities::invokeLater, Duration.ofSeconds(5));
        try {
            SwingUtilities.invokeAndWait(() -> assertTrue(controller.send("use tool")));
            assertTrue(failed.await(5, TimeUnit.SECONDS));
            assertEquals(1, model.requests.size());
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(controller.isBusy());
                assertTrue(controller.send("follow up"));
            });
            assertTrue(answered.await(5, TimeUnit.SECONDS));
            assertTrue(updates.stream().noneMatch(update -> update.text().contains(PRIVATE)));
            assertTrue(updates.stream().anyMatch(update -> update.kind() == ChatController.Kind.ERROR && update.text().contains("Request failed")));
            noPrivateText(model);
        } finally { SwingUtilities.invokeAndWait(controller::close); }
    }
}
