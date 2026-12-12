package org.protege.ai.chat.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.service.tool.ToolExecutor;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ErrorCode;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.AgentToolExecutor;
import org.protege.ai.core.AgentToolInputContract;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.ToolJsonCodec;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** A per-conversation snapshot of the existing registry, not an independent discovery service. */
final class RegistryTools {
    private final ToolRegistry registry;
    private final AgentToolInputContractFactory contracts;
    private final AgentToolExecutor executor;
    private final ToolJsonCodec codec;
    private final ObjectMapper json;
    private final BooleanSupplier currentContext;

    RegistryTools(ToolRegistry registry, AgentToolInputContractFactory contracts,
                  AgentToolInputProcessor processor, ToolJsonCodec codec, ObjectMapper json,
                  BooleanSupplier currentContext) {
        this.registry = Objects.requireNonNull(registry);
        this.contracts = Objects.requireNonNull(contracts);
        this.executor = new AgentToolExecutor(Objects.requireNonNull(processor));
        this.codec = Objects.requireNonNull(codec);
        this.json = Objects.requireNonNull(json);
        this.currentContext = Objects.requireNonNull(currentContext);
    }

    Map<ToolSpecification, ToolExecutor> snapshot() {
        var result = new LinkedHashMap<ToolSpecification, ToolExecutor>();
        registry.listTools().stream().sorted().forEach(name -> {
            var tool = registry.findTool(name).orElseThrow(() -> new IllegalStateException("A registered tool disappeared."));
            add(result, name, tool);
        });
        return Collections.unmodifiableMap(result);
    }

    private <I extends Record> void add(Map<ToolSpecification, ToolExecutor> result, String name, AgentTool<I> tool) {
        var contract = contracts.forType(tool.getInputType());
        var specification = json.createObjectNode().put("name", name).put("description", tool.getDescription());
        specification.set("parameters", contract.getInputSchema());
        var parsed = ToolSpecification.fromJson(specification.toString());
        result.put(parsed, toolExecutor(name, tool, contract));
    }

    private <I extends Record> ToolExecutor toolExecutor(String name, AgentTool<I> tool, AgentToolInputContract<I> contract) {
        return (request, memoryId) -> {
            checkContext();
            if (!name.equals(request.name()) || registry.findTool(name).orElse(null) != tool) {
                return codec.serialize(AgentToolResult.failed(ErrorCode.NOT_FOUND.name(), "The tool is not registered."));
            }
            var result = executor.execute(tool, request.arguments(), contract);
            checkContext();
            // Preserve the tool's structured JSON/text result; failures retain their existing status/message fields.
            return result instanceof AgentToolResult.Success ? result.message() : codec.serialize(result);
        };
    }

    private void checkContext() {
        if (Thread.currentThread().isInterrupted() || !currentContext.getAsBoolean()) {
            throw new CancellationException("The conversation context changed.");
        }
    }
}
