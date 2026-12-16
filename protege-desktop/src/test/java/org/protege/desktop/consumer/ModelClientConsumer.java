package org.protege.desktop.consumer;

import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import org.protege.ai.kit.langchain.client.ModelClient;
import org.protege.ai.kit.langchain.client.OpenAiModelClient;
import org.protege.ai.kit.langchain.adapter.LangChainToolAdapter;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.AgentToolExecutor;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.ai.kit.tools.FindEntitiesTool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.invocation.InvocationContext;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.ModelConnectionSettings;

/** Compiled third-party-style consumer; installed with imports, no embedded SDK or fixture dependencies. */
public final class ModelClientConsumer {
    public static String run(String endpoint) {
        // The host has installed its existing in-memory PreferencesManager fixture.
        var settings = ModelConnectionSettings.application();
        require(settings.snapshot().model().equals("local-only"), "Default settings snapshot from isolated fixture");
        var changes = new java.util.concurrent.atomic.AtomicInteger();
        Runnable changed = changes::incrementAndGet;
        settings.addListener(changed);
        try {
            try (ModelClient unused = new OpenAiModelClient(settings.snapshot())) {
                require(unused.model() != null, "Default snapshot can configure a client without inference");
            }
            // Explicit plugin configuration is independent of the default Preferences endpoint/model/key.
            var own = new ModelConnection(endpoint + "/chat/completions", "consumer-local", 5, 0.4,
                    "synthetic-consumer-key".toCharArray());
            try (ModelClient first = new OpenAiModelClient(own);
                 ModelClient second = new OpenAiModelClient(own)) {
                ChatModel firstModel = first.model(), secondModel = second.model();
                require(first != second && firstModel != secondModel, "Each plugin owns a distinct client/model");
                require(firstModel.provider() == ModelProvider.OPEN_AI, "Provider enum identity");
                require(firstModel.defaultRequestParameters().modelName().equals("consumer-local"), "Explicit model wins");
                require(firstModel.defaultRequestParameters().temperature().equals(0.4), "Explicit temperature");
                require(firstModel.listeners().isEmpty(), "No request logging listeners");
                firstModel.supportedCapabilities();
                ChatRequest request = ChatRequest.builder().messages(UserMessage.from("first-only")).build();
                ChatResponse response = firstModel.chat(request);
                require(response.aiMessage().text().equals("loopback-ok"), "Rich SDK request/response/message API");
                require(response.metadata().tokenUsage().totalTokenCount() == 3, "Token usage API identity");
                require(response.finishReason() == FinishReason.STOP, "Finish reason enum identity");
                first.close(); first.close();
                require(((OpenAiModelClient) first).isClosed(), "Close is idempotent");
                require(first.model() == firstModel, "Borrowed model remains accessible, but must not be used after close");
                require(!((OpenAiModelClient) second).isClosed(), "Closing one owner does not close another");
                require(secondModel.chat(java.util.List.of(UserMessage.from("second-only")))
                        .aiMessage().text().equals("loopback-ok"), "Second owner works after first closes");
                second.close(); second.close();
            }
        } finally { settings.removeListener(changed); }
        settings.apply(settings.values(), null);
        require(changes.get() == 0, "Consumer removed settings listener on disposal");
        return "owned independent clients; default isolated settings and explicit config; rich SDK API; two loopback requests; idempotent close";
    }

    public static String verifyTools(ToolRegistry registry) throws Exception {
        require(registry.findTool("findEntities").orElseThrow() instanceof FindEntitiesTool,
                "Actual exported tool and registry API share identity");
        var json = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(json.reader(), json.writer());
        var adapter = new LangChainToolAdapter(new AgentToolInputContractFactory(json),
                new AgentToolExecutor(new AgentToolInputProcessor(codec)));
        var bindings = adapter.adapt(registry);
        require(bindings.size() == 3, "Adapt all three real registered tools");
        var invocation = InvocationContext.builder().chatMemoryId("consumer-only").build();
        for (var binding : bindings.entrySet()) {
            String name = binding.getKey().name();
            require(binding.getKey().parameters().properties().size() == 1, "SDK tool JSON schema API");
            String input = name.equals("findEntities") ? "{\"query\":\"example.org\"}" :
                    "{\"classIri\":\"https://example.org/" + (name.equals("listParentClasses") ? "A" : "B") + "\"}";
            var call = ToolExecutionRequest.builder().id("external-tool").name(name).arguments(input).build();
            String result = binding.getValue().execute(call, "consumer-only");
            int expected = name.equals("findEntities") ? 2 : 1;
            String prefix = "status: SUCCESS\nmessage:\n";
            require(result.startsWith(prefix), "Existing core result text envelope");
            require(json.readTree(result.substring(prefix.length())).path("entities").size() == expected,
                    "Actual adapted tool executes: " + name);
            var contextual = binding.getValue().executeWithContext(call, invocation);
            require(!contextual.isError() && contextual.resultText().equals(result),
                    "ToolExecutor context/result public SDK types link and execute");
        }
        return "external exported adapter/core/API/Jackson identity; 3 registered tools adapted and executed";
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
