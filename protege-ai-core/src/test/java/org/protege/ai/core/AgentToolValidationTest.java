package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolSource;
import org.protege.ai.api.ToolNullable;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class AgentToolValidationTest {
    public enum Scope { DIRECT, ALL }
    public record Search(String label,
                         @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope,
                         @JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String note) {}
    public record RequiredDefault(@JsonProperty(isRequired = OptBoolean.TRUE, defaultValue = "\"ALL\"") Scope scope) {}
    public record OptionalWithoutValue(@JsonProperty(isRequired = OptBoolean.FALSE) String text) {}
    public record BadJson(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "ALL") Scope scope) {}
    public record BadEnum(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"WRONG\"") Scope scope) {}
    public record BadNull(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "null") String text) {}
    public record BadNumber(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "2147483648") int count) {}
    public record NullablePrimitive(@ToolNullable int count) {}
    public record RecursiveDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "{}") RecursiveDefault next) {}

    private AgentToolJsonService jsonTools() {
        var definition = new AgentToolDefinition<>("test", "Validate declarations", Search.class, String.class);
        return new AgentToolJsonService(List.of(new AgentToolSource<Search, String>() {
            public String getId() { return "test.validation"; }
            public AgentToolDefinition<Search, String> getDefinition() { return definition; }
            public AgentTool<Search, String> newInstance() {
                return new ToolStub<>(definition, args -> { throw new AssertionError("Discovery must not execute tools"); });
            }
        }));
    }

    @Test
    public void rejectsInvalidDeclarationsBeforeConstructingATool() {
        for (Class<?> input : List.of(RequiredDefault.class, OptionalWithoutValue.class, BadJson.class,
                BadEnum.class, BadNull.class, BadNumber.class, NullablePrimitive.class, RecursiveDefault.class)) {
            var created = new AtomicInteger();
            var jsonTools = new AgentToolJsonService(List.of(new AgentToolSource<Object, String>() {
                public String getId() { return "test.invalid"; }
                @SuppressWarnings("unchecked")
                public AgentToolDefinition<Object, String> getDefinition() {
                    return new AgentToolDefinition<>("test", "Invalid declaration", (Class<Object>) input, String.class);
                }
                public AgentTool<Object, String> newInstance() { created.incrementAndGet(); return new ToolStub<>(getDefinition(), args -> "ok"); }
            }));
            assertEquals(input.getName(), 0, created.get());
            assertTrue(input.getName(), jsonTools.registry().listTools().isEmpty());
            jsonTools.dispose();
        }
    }

    @Test
    public void discoveryAdvertisesOptionalDefaultAndNullRules() throws Exception {
        var jsonTools = jsonTools();
        var schema = new ObjectMapper().readTree(jsonTools.findSchemas("test").orElseThrow().inputSchema());
        assertEquals("[\"label\"]", schema.get("required").toString());
        assertEquals("ALL", schema.at("/properties/scope/default").asText());
        assertTrue(schema.at("/properties/note/type").toString().contains("null"));
        jsonTools.dispose();
    }

    @Test
    public void loadsSchemaResourcesEvenWhenTheCallerCannotSeeThem() {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(new ClassLoader(null) {});
            var jsonTools = jsonTools();
            assertTrue(jsonTools.findSchemas("test").isPresent());
            jsonTools.dispose();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
