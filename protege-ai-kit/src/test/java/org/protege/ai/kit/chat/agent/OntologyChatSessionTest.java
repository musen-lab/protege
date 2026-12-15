package org.protege.ai.kit.chat.agent;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.eclipse.core.runtime.IExtension;
import org.junit.Before;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ErrorCode;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.protege.ai.kit.tools.*;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class OntologyChatSessionTest {
    private com.fasterxml.jackson.databind.ObjectMapper json;
    private ToolJsonCodec codec;
    private OWLOntology ontology;
    private AgentToolRegistry registry;
    private String a;
    private String b;

    @Before public void setUp() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        ontology = manager.createOntology(IRI.create("https://example.org/ontology"));
        var factory = manager.getOWLDataFactory();
        var classA = factory.getOWLClass(IRI.create("https://example.org/A"));
        var classB = factory.getOWLClass(IRI.create("https://example.org/B"));
        var classC = factory.getOWLClass(IRI.create("https://example.org/C"));
        a = classA.getIRI().toString(); b = classB.getIRI().toString();
        for (var cls : List.of(classA, classB, classC)) manager.addAxiom(ontology, factory.getOWLDeclarationAxiom(cls));
        for (var cls : List.of(classA, classC)) manager.addAxiom(ontology,
                factory.getOWLAnnotationAssertionAxiom(factory.getRDFSLabel(), cls.getIRI(), factory.getOWLLiteral("Shared", "en")));
        manager.addAxiom(ontology, factory.getOWLSubClassOfAxiom(classA, classB));
        json = ToolJsonConfiguration.createJsonMapper();
        codec = new ToolJsonCodec(json.reader(), json.writer());
        registry = new AgentToolRegistry(List.of(source(new FindEntitiesTool(() -> ontology, codec)),
                source(new ListParentClassesTool(() -> ontology, codec)), source(new ListChildClassesTool(() -> ontology, codec))));
    }

    private <I extends Record> AgentToolPlugin<I> source(AgentTool<I> tool) {
        var extension = mock(IExtension.class);
        String id = "test." + tool.getName();
        when(extension.getUniqueIdentifier()).thenReturn(id);
        return new AgentToolPlugin<>(extension, null) {
            @Override public AgentTool<I> newInstance() { return tool; }
        };
    }

    private OntologyChatSession registrySession(ChatModel model, BooleanSupplier current) {
        var bindings = new LangChainToolAdapter(registry, new AgentToolInputContractFactory(json),
                new AgentToolInputProcessor(codec), codec, json, current).adapt();
        return new OntologyChatSession(model, bindings, current);
    }

    private static AiMessage call(String name, String arguments) {
        return AiMessage.from(ToolExecutionRequest.builder().id("call-" + name).name(name).arguments(arguments).build());
    }

    private ToolExecutionResultMessage lastTool(ChatRequest request) {
        return request.messages().stream().filter(ToolExecutionResultMessage.class::isInstance)
                .map(ToolExecutionResultMessage.class::cast).reduce((left, right) -> right).orElseThrow();
    }

    @Test public void actualAiServicesCallsAdaptedToolsForSearchParentsChildrenAndFollowUp() throws Exception {
        var model = new ScriptedModel();
        model.add(request -> {
            assertEquals(3, request.parameters().toolSpecifications().size());
            return call("findEntities", "{\"query\":\"shared\"}");
        });
        model.add(request -> {
            var result = codec.deserialize(lastTool(request).text(), EntityResults.class);
            assertEquals(2, result.entities().size());
            assertEquals(List.of(a, "https://example.org/C"), result.entities().stream().map(EntityResults.Entity::identifier).toList());
            assertTrue(result.entities().stream().allMatch(entity -> entity.labels().getFirst().value().equals("Shared")));
            return AiMessage.from("Two matching IRIs: A and C. Which full IRI do you mean?");
        });
        model.add(request -> {
            assertTrue(request.messages().stream().filter(UserMessage.class::isInstance).map(UserMessage.class::cast)
                    .anyMatch(message -> message.singleText().equals("Find Shared")));
            return call("listParentClasses", "{\"classIri\":\"" + a + "\"}");
        });
        model.add(request -> {
            assertEquals(b, codec.deserialize(lastTool(request).text(), EntityResults.class).entities().getFirst().identifier());
            return call("listChildClasses", "{\"classIri\":\"" + b + "\"}");
        });
        model.add(request -> {
            assertEquals(a, codec.deserialize(lastTool(request).text(), EntityResults.class).entities().getFirst().identifier());
            return AiMessage.from("The asserted parent is B; B has A as a direct asserted child.");
        });
        var before = ontology.getAxioms();
        try (var session = registrySession(model, () -> true)) {
            assertTrue(session.reply("Find Shared").contains("Which full IRI"));
            assertTrue(session.reply(a).contains("asserted parent is B"));
        }
        assertEquals(5, model.requests.size());
        assertEquals(before, ontology.getAxioms());
    }

    @Test public void invalidArgumentsAndUnknownToolCallsBecomeSafeResultsThroughRealToolLoop() throws Exception {
        var model = new ScriptedModel();
        model.add(request -> call("listParentClasses", "{\"classIri\":42}"));
        model.add(request -> {
            assertEquals("INVALID_ARGUMENTS", jsonRead(lastTool(request).text(), "status"));
            return call("listParentClasses", "null");
        });
        model.add(request -> {
            assertEquals("INVALID_ARGUMENTS", jsonRead(lastTool(request).text(), "status"));
            return call("deleteOntology", "{}");
        });
        model.add(request -> {
            assertEquals(AgentToolResult.failed(ErrorCode.NOT_FOUND.name(), "The requested tool is unknown").asText(), lastTool(request).text());
            return AiMessage.from("Please provide a full class IRI; deletion is unavailable.");
        });
        var before = ontology.getAxioms();
        try (var session = registrySession(model, () -> true)) {
            assertTrue(session.reply("bad requests").contains("unavailable"));
        }
        assertEquals(before, ontology.getAxioms());
    }

    private String jsonRead(String value, String field) {
        try { return json.readTree(value).path(field).asText(); }
        catch (Exception e) { throw new AssertionError(e); }
    }

    @Test @SuppressWarnings("unchecked")
    public void adaptCapturesReadOnlySessionBindingsWithoutOwningOrReplacingTheRegistry() throws Exception {
        var adapter = new LangChainToolAdapter(registry, new AgentToolInputContractFactory(json),
                new AgentToolInputProcessor(codec), codec, json, () -> true);
        var captured = adapter.adapt();
        assertEquals(List.of("findEntities", "listChildClasses", "listParentClasses"),
                captured.keySet().stream().map(specification -> specification.name()).toList());
        assertThrows(UnsupportedOperationException.class, captured::clear);
        AgentTool<FindEntitiesTool.Arguments> late = mock(AgentTool.class);
        when(late.getName()).thenReturn("lateTool"); when(late.getDescription()).thenReturn("Late registered test tool");
        when(late.getInputType()).thenReturn(FindEntitiesTool.Arguments.class);
        assertTrue(registry.register(source(late)));
        assertEquals(3, captured.size()); assertEquals(4, adapter.adapt().size());
        var search = captured.entrySet().stream().filter(entry -> entry.getKey().name().equals("findEntities")).findFirst().orElseThrow().getValue();
        var request = ToolExecutionRequest.builder().id("adapter-search").name("findEntities").arguments("{\"query\":\"shared\"}").build();
        assertEquals(2, codec.deserialize(search.execute(request, null), EntityResults.class).entities().size());
        registry.dispose();
        assertEquals("NOT_FOUND", jsonRead(search.execute(request, null), "status"));
        assertEquals("Captured metadata survives registry disposal but cannot run removed tools", 3, captured.size());
        verify(late, never()).execute(any());
    }

    @Test public void separateSessionsHaveIndependentConversationMemory() {
        var model = new ScriptedModel();
        model.add(request -> AiMessage.from("first reply"));
        model.add(request -> {
            assertFalse(request.messages().stream().filter(UserMessage.class::isInstance).map(UserMessage.class::cast)
                    .anyMatch(message -> message.singleText().equals("private first session")));
            return AiMessage.from("second reply");
        });
        try (var first = registrySession(model, () -> true);
             var second = registrySession(model, () -> true)) {
            assertEquals("first reply", first.reply("private first session"));
            assertEquals("second reply", second.reply("new session"));
        }
    }

    @Test public void ontologyChangeDuringModelCallPreventsAnyLateToolExecution() {
        var current = new AtomicBoolean(true);
        var model = new ScriptedModel();
        model.add(request -> { current.set(false); return call("listParentClasses", "{\"classIri\":\"" + a + "\"}"); });
        try (var session = registrySession(model, current::get)) {
            assertThrows(CancellationException.class, () -> session.reply("parents"));
        }
        assertEquals(1, model.requests.size());
    }

    @Test public void repeatedToolCallsAreBoundedByAiServicesNotAManualLoop() {
        var model = new ScriptedModel();
        model.fallback = request -> call("findEntities", "{\"query\":\"shared\"}");
        try (var session = registrySession(model, () -> true)) {
            assertThrows(RuntimeException.class, () -> session.reply("loop"));
        }
        assertTrue(model.requests.size() >= 8);
        assertTrue(model.requests.size() <= 10);
    }

    @Test public void closedOrInterruptedSessionsDoNotInvokeTheModel() {
        var model = new ScriptedModel();
        var session = registrySession(model, () -> true);
        session.close();
        assertThrows(CancellationException.class, () -> session.reply("closed"));
        var interrupted = registrySession(model, () -> true);
        try {
            Thread.currentThread().interrupt();
            assertThrows(CancellationException.class, () -> interrupted.reply("interrupted"));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            interrupted.close();
        }
        assertTrue(model.requests.isEmpty());
    }

    private static final class ScriptedModel implements ChatModel {
        final ArrayDeque<Function<ChatRequest, AiMessage>> script = new ArrayDeque<>();
        final List<ChatRequest> requests = new ArrayList<>();
        Function<ChatRequest, AiMessage> fallback;
        void add(Function<ChatRequest, AiMessage> step) { script.add(step); }
        @Override public ChatResponse doChat(ChatRequest request) {
            requests.add(request);
            var next = script.poll();
            if (next == null) next = fallback;
            if (next == null) throw new AssertionError("Unexpected model call");
            return ChatResponse.builder().aiMessage(next.apply(request)).build();
        }
    }
}
