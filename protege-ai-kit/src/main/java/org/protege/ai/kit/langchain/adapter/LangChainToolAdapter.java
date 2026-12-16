package org.protege.ai.kit.langchain.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.service.tool.ToolExecutor;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.*;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Adapts registered Protégé tools to LangChain4j bindings without taking ownership of the registry or tools. */
public final class LangChainToolAdapter {

    private final AgentToolInputContractFactory contracts;
    private final AgentToolExecutor executor;

    private static final ObjectMapper mapper = ToolJsonConfiguration.createJsonMapper();

    public LangChainToolAdapter(AgentToolInputContractFactory contracts, AgentToolExecutor executor) {
        this.contracts = Objects.requireNonNull(contracts);
        this.executor = Objects.requireNonNull(executor);
    }

    public Map<ToolSpecification, ToolExecutor> adapt(ToolRegistry registry) {
        var result = new LinkedHashMap<ToolSpecification, ToolExecutor>();
        registry.listTools().forEach(name -> {
            var tool = registry.findTool(name).orElseThrow(() -> new IllegalStateException("A registered tool disappeared."));
            add(result, name, tool);
        });
        return Collections.unmodifiableMap(result);
    }

    private <I extends Record> void add(Map<ToolSpecification, ToolExecutor> result, String name, AgentTool<I> tool) {
        var contract = contracts.forType(tool.getInputType());
        var specification = mapper.createObjectNode()
                .put("name", name)
                .put("description", tool.getDescription());
        specification.set("parameters", contract.getInputSchema());
        var parsed = ToolSpecification.fromJson(specification.toString());
        result.put(parsed, toolExecutor(tool, contract));
    }

    private <I extends Record> ToolExecutor toolExecutor(AgentTool<I> tool, AgentToolInputContract<I> contract) {
        return (request, memoryId) -> executor.execute(tool, request.arguments(), contract).asText();
    }
}
