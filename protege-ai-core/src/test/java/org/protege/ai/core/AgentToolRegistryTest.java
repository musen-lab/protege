package org.protege.ai.core;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolSource;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class AgentToolRegistryTest {
    private static final AgentToolDefinition<String, String> DEFINITION =
            new AgentToolDefinition<>("test_tool", "Test tool", String.class, String.class);

    private AgentToolSource<String, String> source(String id, AgentTool<String, String> tool) {
        return source(id, DEFINITION, tool);
    }

    private AgentToolSource<String, String> source(String id, AgentToolDefinition<String, String> definition,
                                                  AgentTool<String, String> tool) {
        return new AgentToolSource<>() {
            public String getId() { return id; }
            public AgentToolDefinition<String, String> getDefinition() { return definition; }
            public AgentTool<String, String> newInstance() { return tool; }
        };
    }

    private ToolStub<String, String> tool(AgentToolDefinition<String, String> definition) {
        return new ToolStub<>(definition, input -> { throw new AssertionError("Registry must not execute tools"); });
    }

    @Test
    public void rejectsMismatchedOrMissingDefinitionsBeforeInitializationAndDisposesTool() {
        var differentName = new AgentToolDefinition<>("other", "Test tool", String.class, String.class);
        var differentDescription = new AgentToolDefinition<>("test_tool", "Other description", String.class, String.class);
        for (var definition : Arrays.asList(differentName, differentDescription, null)) {
            var initialized = new AtomicInteger();
            var disposed = new AtomicInteger();
            AgentTool<String, String> tool = new AgentTool<>() {
                public AgentToolDefinition<String, String> getDefinition() { return definition; }
                public void initialise() { initialized.incrementAndGet(); }
                public String execute(String input) { throw new AssertionError(); }
                public void dispose() { disposed.incrementAndGet(); }
            };
            var jsonTools = new AgentToolJsonService(List.of(source("plugin.mismatch", tool)));
            assertTrue(jsonTools.registry().listTools().isEmpty());
            assertTrue(jsonTools.findSchemas(DEFINITION.name()).isEmpty());
            assertEquals(0, initialized.get());
            assertEquals(1, disposed.get());
            jsonTools.dispose();
            assertEquals(1, disposed.get());
        }
    }

    @Test
    public void acceptsEqualDefinitionsWithoutRequiringTheSameObject() {
        var equivalent = new AgentToolDefinition<>(DEFINITION.name(), DEFINITION.description(),
                DEFINITION.argumentType(), DEFINITION.resultType());
        assertNotSame(DEFINITION, equivalent);
        var registry = new AgentToolRegistry(List.of(source("plugin.equivalent", tool(equivalent))));
        assertEquals(DEFINITION, registry.findTool(DEFINITION.name()).orElseThrow());
        registry.dispose();
    }

    @Test
    public void listsAndFindsSuppliedToolWithoutInvokingIt() {
        var registry = new AgentToolRegistry(List.of(source("first", tool(DEFINITION))));
        assertEquals(List.of(DEFINITION), registry.listTools());
        assertEquals(DEFINITION, registry.findTool("test_tool").orElseThrow());
        assertTrue(registry.findTool("missing").isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> registry.listTools().clear());
        registry.dispose();
    }

    @Test
    public void rejectsDuplicateBeforeInstantiationAndLogsBothSources() {
        Logger logger = (Logger) LoggerFactory.getLogger(AgentToolRegistry.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        var registry = new AgentToolRegistry(List.of(source("plugin.first", tool(DEFINITION))));
        try {
            AgentToolSource<String, String> duplicate = new AgentToolSource<>() {
                public String getId() { return "plugin.second"; }
                public AgentToolDefinition<String, String> getDefinition() { return DEFINITION; }
                public AgentTool<String, String> newInstance() { throw new AssertionError("Must not construct duplicate"); }
            };
            assertFalse(registry.register(duplicate));
            assertEquals(List.of(DEFINITION), registry.listTools());
            assertTrue(appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                    .anyMatch(message -> message.contains("plugin.first") && message.contains("plugin.second")));
        } finally {
            registry.dispose();
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    public void initializesAndDisposesOwnedToolsExactlyOnceInReverseOrder() {
        var initialized = new AtomicInteger();
        var disposed = new ArrayList<String>();
        var registry = new AgentToolRegistry(List.of());
        for (String name : List.of("first", "second")) {
            var definition = new AgentToolDefinition<>(name, "Test tool", String.class, String.class);
            AgentTool<String, String> tool = new AgentTool<>() {
                public AgentToolDefinition<String, String> getDefinition() { return definition; }
                public void initialise() { initialized.incrementAndGet(); }
                public String execute(String input) { throw new AssertionError(); }
                public void dispose() { disposed.add(name); }
            };
            assertTrue(registry.register(source(name, definition, tool)));
        }
        assertEquals(2, initialized.get());
        registry.dispose();
        registry.dispose();
        assertEquals(List.of("second", "first"), disposed);
        assertTrue(registry.listTools().isEmpty());
        assertTrue(registry.findTool("first").isEmpty());
        assertThrows(IllegalStateException.class, () -> registry.register(source("third", tool(DEFINITION))));
    }

    @Test
    public void cleansUpFailedInitializationKeepsNameClaimAndLoadsNextSource() {
        var disposed = new AtomicInteger();
        AgentTool<String, String> broken = new AgentTool<>() {
            public AgentToolDefinition<String, String> getDefinition() { return DEFINITION; }
            public void initialise() { throw new IllegalStateException("Failed to initialize"); }
            public String execute(String input) { throw new AssertionError(); }
            public void dispose() { disposed.incrementAndGet(); }
        };
        var other = new AgentToolDefinition<>("other_tool", "Other tool", String.class, String.class);
        var registry = new AgentToolRegistry(List.of(source("broken", broken), source("working", other, tool(other))));
        assertEquals(1, disposed.get());
        assertTrue(registry.findTool(DEFINITION.name()).isEmpty());
        assertEquals(List.of(other), registry.listTools());
        assertFalse(registry.register(source("duplicate", tool(DEFINITION))));
        registry.dispose();
        assertEquals(1, disposed.get());
    }

    @Test
    public void registriesDoNotShareInstances() {
        var instances = new AtomicInteger();
        AgentToolSource<String, String> source = new AgentToolSource<>() {
            public String getId() { return "factory"; }
            public AgentToolDefinition<String, String> getDefinition() { return DEFINITION; }
            public AgentTool<String, String> newInstance() { instances.incrementAndGet(); return tool(DEFINITION); }
        };
        var first = new AgentToolRegistry(List.of(source));
        var second = new AgentToolRegistry(List.of(source));
        assertEquals(2, instances.get());
        first.dispose();
        assertEquals(List.of(DEFINITION), second.listTools());
        second.dispose();
    }
}
