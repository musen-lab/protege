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
    private static class TrackingTool implements AgentTool<String, String> {
        String name = "test_tool";
        String description = "Test tool";
        Class<String> input = String.class;
        Class<String> output = String.class;
        int initialized;
        int disposed;
        boolean failInitialization;
        final List<String> disposalOrder;

        TrackingTool() { this(new ArrayList<>()); }
        TrackingTool(List<String> disposalOrder) { this.disposalOrder = disposalOrder; }
        public String getName() { return name; }
        public String getDescription() { return description; }
        public Class<String> getInputType() { return input; }
        public Class<String> getOutputType() { return output; }
        public String execute(String input) { throw new AssertionError("Discovery must not execute tools"); }
        public void initialise() {
            initialized++;
            if (failInitialization) { throw new IllegalStateException("Failed to initialize"); }
        }
        public void dispose() { disposed++; disposalOrder.add(name); }
    }

    private static <I, O> AgentToolPlugin<I, O> source(String id, AgentTool<I, O> tool) {
        return new AgentToolPlugin<>(TestPluginRuntime.extension(id, "unused"), null) {
            public AgentTool<I, O> newInstance() { return tool; }
        };
    }

    @Test
    public void listsAndFindsOwnedToolsWithoutInvokingThem() {
        var tool = new TrackingTool();
        var registry = new AgentToolRegistry(List.of(source("first", tool)));
        assertEquals(List.of(tool), registry.listTools());
        assertSame(tool, registry.findTool("test_tool").orElseThrow());
        assertTrue(registry.findTool("missing").isEmpty());
        assertEquals(String.class, tool.getInputType());
        assertEquals(String.class, tool.getOutputType());
        assertThrows(UnsupportedOperationException.class, () -> registry.listTools().clear());
        registry.dispose();
    }

    @Test
    public void rejectsBlankOrMissingMetadataBeforeInitializationAndDisposesEachTool() {
        for (String value : Arrays.asList(null, "", " ")) {
            var badName = new TrackingTool();
            badName.name = value;
            assertRejected(badName);
            var badDescription = new TrackingTool();
            badDescription.description = value;
            assertRejected(badDescription);
        }
        var badInput = new TrackingTool();
        badInput.input = null;
        assertRejected(badInput);
        var badOutput = new TrackingTool();
        badOutput.output = null;
        assertRejected(badOutput);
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
    public void rejectsGenericAndPrimitiveRootsWithoutInferringGenericArguments() {
        for (Class<?> type : List.of(List.class, java.util.Map.class, java.util.Optional.class, int.class, void.class)) {
            assertRejectedRoot(type, String.class);
            assertRejectedRoot(String.class, type);
        }
    }

    private <I, O> void assertRejectedRoot(Class<I> input, Class<O> output) {
        var registry = new AgentToolRegistry(List.of(source("invalid.root",
                new ToolStub<>("test", "Invalid root", input, output, args -> null))));
        assertTrue(input + " / " + output, registry.listTools().isEmpty());
        registry.dispose();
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
        assertEquals(List.of(working), registry.listTools());
        var duplicate = new TrackingTool();
        assertFalse(registry.register(source("duplicate", duplicate)));
        assertEquals(0, duplicate.initialized);
        assertEquals(1, duplicate.disposed);
        registry.dispose();
        assertEquals(1, broken.disposed);
    }

    @Test
    public void registryDoesNotRequireJsonSupportedTypes() {
        var tool = new ToolStub<>("java_only", "Java object input", Object.class, String.class, args -> "ok");
        var registry = new AgentToolRegistry(List.of());
        assertTrue(registry.register(source("java.only", tool)));
        assertSame(tool, registry.findTool("java_only").orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> new ToolJsonCodec<>(Object.class, String.class));
        assertSame(tool, registry.findTool("java_only").orElseThrow());
        registry.dispose();
    }

    @Test
    public void metadataFailureIsIsolatedAndDisposesConstructedTool() {
        var broken = new TrackingTool() {
            public String getName() { throw new IllegalStateException("Broken metadata"); }
        };
        var working = new TrackingTool();
        var registry = new AgentToolRegistry(List.of(source("broken", broken), source("working", working)));
        assertEquals(List.of(working), registry.listTools());
        assertEquals(1, broken.disposed);
        registry.dispose();
    }
}
