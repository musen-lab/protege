package org.protege.ai.core;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class AgentToolRegistryTest {
    public record Arguments(String value) {}
    public record JavaOnlyArguments(Object value) {}
    public record GenericArguments<T>(T value) {}

    private static class TrackingTool implements AgentTool<Arguments> {
        String name = "test_tool";
        String description = "Test tool";
        Class<Arguments> input = Arguments.class;
        int initialized;
        int disposed;
        boolean failInitialization;
        final List<String> disposalOrder;
        TrackingTool() { this(new ArrayList<>()); }
        TrackingTool(List<String> order) { disposalOrder = order; }
        public String getName() { return name; }
        public String getDescription() { return description; }
        public Class<Arguments> getInputType() { return input; }
        public String execute(Arguments input) { throw new AssertionError("Discovery must not execute tools"); }
        public void initialise() {
            initialized++;
            if (failInitialization) throw new IllegalStateException("Failed to initialize");
        }
        public void dispose() { disposed++; disposalOrder.add(name); }
    }

    private static <I extends Record> AgentToolPlugin<I> source(String id, AgentTool<I> tool) {
        return new AgentToolPlugin<>(TestPluginRuntime.extension(id, "unused"), null) {
            public AgentTool<I> newInstance() { return tool; }
        };
    }

    @Test
    public void listsAndFindsOwnedToolsWithoutInvokingThem() {
        var tool = new TrackingTool();
        var registry = new AgentToolRegistry(List.of(source("first", tool)));
        var snapshot = registry.listTools();
        assertEquals(List.of(tool.getName()), snapshot);
        assertSame(tool, registry.findTool("test_tool").orElseThrow());
        assertTrue(registry.findTool("missing").isEmpty());
        assertEquals(Arguments.class, tool.getInputType());
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        var second = new TrackingTool();
        second.name = "second_tool";
        assertTrue(registry.register(source("second", second)));
        assertEquals(List.of(tool.getName()), snapshot);
        var expanded = registry.listTools();
        assertEquals(List.of(tool.getName(), second.getName()), expanded);
        registry.dispose();
        assertTrue(registry.listTools().isEmpty());
        assertEquals(List.of(tool.getName()), snapshot);
        assertEquals(List.of(tool.getName(), second.getName()), expanded);
    }

    @Test
    public void rejectsBlankOrMissingMetadataBeforeInitializationAndDisposesEachTool() {
        for (String value : Arrays.asList(null, "", " ")) {
            var name = new TrackingTool();
            name.name = value;
            assertRejected(name);
            var description = new TrackingTool();
            description.description = value;
            assertRejected(description);
        }
        var input = new TrackingTool();
        input.input = null;
        assertRejected(input);
    }

    private void assertRejected(TrackingTool tool) {
        var registry = new AgentToolRegistry(List.of(source("invalid", tool)));
        assertTrue(registry.listTools().isEmpty());
        assertEquals(0, tool.initialized);
        assertEquals(1, tool.disposed);
        registry.dispose();
        assertEquals(1, tool.disposed);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void inputMetadataMustNameAnActualNonGenericRecord() {
        for (Class<?> type : List.of(String.class, List.class, Object.class, Record.class, GenericArguments.class, int.class)) {
            var tool = new TrackingTool();
            tool.input = (Class<Arguments>) type; // Simulates incorrect metadata despite the generic bound.
            assertRejected(tool);
        }
    }

    @Test
    public void rejectsDuplicateBeforeInitializationDisposesItAndLogsBothSources() {
        Logger logger = (Logger) LoggerFactory.getLogger(AgentToolRegistry.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        var original = new TrackingTool();
        var duplicate = new TrackingTool();
        var registry = new AgentToolRegistry(List.of(source("plugin.first", original)));
        try {
            assertFalse(registry.register(source("plugin.second", duplicate)));
            assertSame(original, registry.findTool(original.name).orElseThrow());
            assertEquals(0, duplicate.initialized);
            assertEquals(1, duplicate.disposed);
            assertEquals(0, original.disposed);
            assertTrue(appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                    .anyMatch(message -> message.contains("plugin.first") && message.contains("plugin.second")));
        } finally {
            registry.dispose();
            logger.detachAppender(appender);
            appender.stop();
        }
        assertEquals(1, original.disposed);
        assertEquals(1, duplicate.disposed);
    }

    @Test
    public void initializesAndDisposesOwnedToolsExactlyOnceInReverseOrder() {
        var order = new ArrayList<String>();
        var first = new TrackingTool(order);
        first.name = "first";
        var second = new TrackingTool(order);
        second.name = "second";
        var registry = new AgentToolRegistry(List.of(source("first", first), source("second", second)));
        assertEquals(1, first.initialized);
        assertEquals(1, second.initialized);
        registry.dispose();
        registry.dispose();
        assertEquals(List.of("second", "first"), order);
        assertTrue(registry.listTools().isEmpty());
        assertTrue(registry.findTool("first").isEmpty());
        assertThrows(IllegalStateException.class, () -> registry.register(source("third", new TrackingTool())));
    }

    @Test
    public void failedInitializationKeepsNameClaimAndDoesNotPreventOtherToolsLoading() {
        var broken = new TrackingTool();
        broken.failInitialization = true;
        var working = new TrackingTool();
        working.name = "other_tool";
        var registry = new AgentToolRegistry(List.of(source("broken", broken), source("working", working)));
        assertEquals(1, broken.disposed);
        assertTrue(registry.findTool(broken.name).isEmpty());
        assertEquals(List.of(working.getName()), registry.listTools());
        var duplicate = new TrackingTool();
        assertFalse(registry.register(source("duplicate", duplicate)));
        assertEquals(0, duplicate.initialized);
        assertEquals(1, duplicate.disposed);
        registry.dispose();
        assertEquals(1, broken.disposed);
    }

    @Test
    public void registryDoesNotValidateNestedJsonCompatibility() {
        var tool = new AgentTool<JavaOnlyArguments>() {
            public String getName() { return "java_only"; }
            public String getDescription() { return "Object field in a valid record"; }
            public Class<JavaOnlyArguments> getInputType() { return JavaOnlyArguments.class; }
            public String execute(JavaOnlyArguments args) { return "Completed."; }
        };
        var registry = new AgentToolRegistry(List.of(source("java.only", tool)));
        assertSame(tool, registry.findTool("java_only").orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> new AgentToolInputContractFactory(ToolJsonConfiguration.createJsonMapper()).forType(JavaOnlyArguments.class));
        assertSame(tool, registry.findTool("java_only").orElseThrow());
        registry.dispose();
    }

    @Test
    public void metadataFailureIsIsolatedAndDisposesConstructedTool() {
        var broken = new TrackingTool() { public String getName() { throw new IllegalStateException("Broken metadata"); } };
        var working = new TrackingTool();
        var registry = new AgentToolRegistry(List.of(source("broken", broken), source("working", working)));
        assertEquals(List.of(working.getName()), registry.listTools());
        assertEquals(1, broken.disposed);
        registry.dispose();
    }
}
