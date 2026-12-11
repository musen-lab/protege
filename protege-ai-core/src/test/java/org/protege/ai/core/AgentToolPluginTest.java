package org.protege.ai.core;

import org.eclipse.core.runtime.IExtension;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.protege.editor.core.Disposable;
import org.protege.editor.core.editorkit.Initializers;
import org.protege.editor.core.editorkit.plugin.EditorKitHookPluginImpl;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;

import java.util.HashMap;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class AgentToolPluginTest {
    public record Arguments(String value) {}
    public record EchoData(String value) {}
    public record UnsupportedArguments(Object value) {}

    private OWLEditorKit editorKit() {
        var kit = mock(OWLEditorKit.class);
        when(kit.getId()).thenReturn("OWLEditorKit");
        when(kit.getOWLModelManager()).thenReturn(mock(OWLModelManager.class));
        Map<Object, Disposable> objects = new HashMap<>();
        when(kit.get(any())).thenAnswer(call -> objects.get(call.getArgument(0)));
        doAnswer(call -> { objects.put(call.getArgument(0), call.getArgument(1)); return null; }).when(kit).put(any(), any());
        doAnswer(call -> {
            for (Disposable object : objects.values()) object.dispose();
            objects.clear();
            return null;
        }).when(kit).dispose();
        return kit;
    }

    private AgentToolRegistry startRegistry(OWLEditorKit kit) throws Exception {
        var extension = TestPluginRuntime.extension(AgentToolRegistry.ID, AgentToolRegistry.class.getName());
        var hook = new EditorKitHookPluginImpl(extension, kit).newInstance();
        hook.initialise();
        kit.put(extension.getUniqueIdentifier(), hook);
        return (AgentToolRegistry) hook;
    }

    public static class TestTool implements AgentTool<Arguments> {
        final OWLEditorKit kit;
        final UnaryOperator<String> action;
        boolean initialized;
        int disposed;
        TestTool(OWLEditorKit kit, UnaryOperator<String> action) { this.kit = kit; this.action = action; }
        public String getName() { return "test_tool"; }
        public String getDescription() { return "Test tool"; }
        public Class<Arguments> getInputType() { return Arguments.class; }
        public void initialise() { assertNotNull(kit); assertNotNull(action); initialized = true; }
        public AgentToolResult execute(Arguments input) { return AgentToolResult.success(new EchoData(action.apply(input.value()))); }
        public void dispose() { disposed++; }
    }

    public static class TestFactory implements AgentToolFactory<Arguments> {
        static int constructed;
        public TestFactory() { constructed++; }
        public AgentTool<Arguments> createTool(OWLEditorKit kit) { return new TestTool(kit, String::trim); }
    }
    public static class NullFactory implements AgentToolFactory<Arguments> {
        public AgentTool<Arguments> createTool(OWLEditorKit kit) { return null; }
    }
    public static class ThrowingFactory implements AgentToolFactory<Arguments> {
        public AgentTool<Arguments> createTool(OWLEditorKit kit) throws Exception { throw new Exception("Dependency unavailable"); }
    }
    public static class InvalidToolFactory implements AgentToolFactory<Arguments> {
        static TestTool instance;
        public AgentTool<Arguments> createTool(OWLEditorKit kit) {
            instance = new TestTool(kit, String::trim) { public String getDescription() { return " "; } };
            return instance;
        }
    }
    public static class ReentrantFactory implements AgentToolFactory<Arguments> {
        static AgentToolRegistry fromFactory;
        static AgentToolRegistry fromInitialise;
        public AgentTool<Arguments> createTool(OWLEditorKit kit) {
            fromFactory = AgentToolServices.getRegistry(kit);
            return new TestTool(kit, String::trim) {
                public void initialise() {
                    super.initialise();
                    fromInitialise = AgentToolServices.getRegistry(kit);
                    assertTrue(fromInitialise.findTool(getName()).isEmpty());
                }
            };
        }
    }
    public static class JsonUnsupportedFactory implements AgentToolFactory<UnsupportedArguments> {
        static int initialized;
        static int disposed;
        public AgentTool<UnsupportedArguments> createTool(OWLEditorKit kit) {
            return new AgentTool<>() {
                public String getName() { return "java_only"; }
                public String getDescription() { return "Unsupported JSON field in a valid input record"; }
                public Class<UnsupportedArguments> getInputType() { return UnsupportedArguments.class; }
                public AgentToolResult execute(UnsupportedArguments input) { throw new AssertionError("Must not execute"); }
                public void initialise() { initialized++; }
                public void dispose() { disposed++; }
            };
        }
    }
    public static class NotAFactory {}
    public static class MissingConstructorFactory extends TestFactory { public MissingConstructorFactory(String ignored) {} }

    @Test
    public void loaderCachesFactoryButCreatesFreshConfiguredUninitializedTools() throws Exception {
        TestFactory.constructed = 0;
        var extension = TestPluginRuntime.extension("test.factory", TestFactory.class.getName());
        var kit = editorKit();
        try (var runtime = new TestPluginRuntime(extension)) {
            var plugin = new AgentToolPlugin<Arguments>(extension, kit);
            var first = (TestTool) plugin.newInstance();
            var second = (TestTool) plugin.newInstance();
            assertEquals("test.factory", plugin.getId());
            assertEquals(1, TestFactory.constructed);
            assertNotSame(first, second);
            assertSame(kit, first.kit);
            assertSame(kit, second.kit);
            assertFalse(first.initialized);
            assertFalse(second.initialized);
            var result = (AgentToolResult.Success) first.execute(new Arguments(" hello "));
            assertEquals(new EchoData("hello"), result.payload());
            first.dispose();
            second.dispose();
        }
    }

    @Test
    public void creationFailuresPreserveCauseAndDoNotPublishTools() throws Exception {
        for (Class<?> factory : new Class<?>[] { NullFactory.class, ThrowingFactory.class }) {
            var extension = TestPluginRuntime.extension("test.failure", factory.getName());
            try (var runtime = new TestPluginRuntime(extension)) {
                var plugin = new AgentToolPlugin<Arguments>(extension, editorKit());
                assertNotNull(assertThrows(IllegalStateException.class, plugin::newInstance).getCause());
                var registry = startRegistry(editorKit());
                assertTrue(registry.listTools().isEmpty());
                registry.dispose();
            }
        }
    }

    @Test
    public void invalidFactoryProductIsDisposedWithoutInitialization() throws Exception {
        var extension = TestPluginRuntime.extension("test.metadata", InvalidToolFactory.class.getName());
        try (var runtime = new TestPluginRuntime(extension)) {
            var registry = startRegistry(editorKit());
            assertTrue(registry.listTools().isEmpty());
            assertFalse(InvalidToolFactory.instance.initialized);
            assertEquals(1, InvalidToolFactory.instance.disposed);
            registry.dispose();
            assertEquals(1, InvalidToolFactory.instance.disposed);
        }
    }

    @Test
    public void rejectsWrongFactoryTypesBlankClassesAndMissingConstructors() throws Exception {
        for (String name : new String[] { NotAFactory.class.getName(), " ", MissingConstructorFactory.class.getName() }) {
            var extension = TestPluginRuntime.extension("test.invalid", name);
            try (var runtime = new TestPluginRuntime(extension)) {
                var plugin = new AgentToolPlugin<Arguments>(extension, editorKit());
                assertThrows(Exception.class, plugin::newInstance);
            }
        }
    }

    @Test
    public void hooksEagerlyLoadIndependentWindowToolsAndOwnTheirDisposal() throws Exception {
        var extension = TestPluginRuntime.extension("test.lifecycle", TestFactory.class.getName());
        var firstKit = editorKit();
        var secondKit = editorKit();
        try (var runtime = new TestPluginRuntime(extension)) {
            var first = startRegistry(firstKit);
            var second = startRegistry(secondKit);
            assertSame(first, AgentToolServices.getRegistry(firstKit));
            assertSame(second, AgentToolServices.getRegistry(secondKit));
            var firstTool = (TestTool) first.findTool("test_tool").orElseThrow();
            var secondTool = (TestTool) second.findTool("test_tool").orElseThrow();
            assertNotSame(firstTool, secondTool);
            assertSame(firstKit, firstTool.kit);
            assertSame(secondKit, secondTool.kit);
            assertTrue(firstTool.initialized);
            assertTrue(secondTool.initialized);
            verify(firstKit, times(2)).put(eq(AgentToolRegistry.ID), same(first));
            firstKit.dispose();
            assertEquals(1, firstTool.disposed);
            assertEquals(0, secondTool.disposed);
            secondKit.dispose();
            first.dispose();
            second.dispose();
            assertEquals(1, firstTool.disposed);
            assertEquals(1, secondTool.disposed);
        }
    }

    @Test
    public void gettersNeverCreateTheRegistryBeforeStartupOrAfterClose() throws Exception {
        TestFactory.constructed = 0;
        var kit = editorKit();
        var extension = TestPluginRuntime.extension("test.eager", TestFactory.class.getName());
        try (var runtime = new TestPluginRuntime(extension)) {
            assertThrows(IllegalStateException.class, () -> AgentToolServices.getRegistry(kit));
            verify(kit, never()).put(any(), any());
            assertEquals(0, TestFactory.constructed);
            var registry = startRegistry(kit);
            var tool = (TestTool) registry.findTool("test_tool").orElseThrow();
            registry.initialise();
            assertEquals(1, TestFactory.constructed);
            assertSame(tool, registry.findTool("test_tool").orElseThrow());
            registry.dispose();
            assertThrows(IllegalStateException.class, () -> AgentToolServices.getRegistry(kit));
            kit.dispose();
            assertEquals(1, tool.disposed);
        }
    }

    @Test
    public void toolStartupCallbacksFindTheSamePublishedRegistry() throws Exception {
        var kit = editorKit();
        var extension = TestPluginRuntime.extension("test.reentrant", ReentrantFactory.class.getName());
        try (var runtime = new TestPluginRuntime(extension)) {
            var registry = startRegistry(kit);
            assertSame(registry, ReentrantFactory.fromFactory);
            assertSame(registry, ReentrantFactory.fromInitialise);
            assertEquals(1, registry.listTools().size());
            kit.dispose();
        }
    }

    @Test
    public void hookLoadsRecordInputsWithoutCheckingNestedJsonCompatibility() throws Exception {
        JsonUnsupportedFactory.initialized = 0;
        JsonUnsupportedFactory.disposed = 0;
        var kit = editorKit();
        var extension = TestPluginRuntime.extension("test.schema", JsonUnsupportedFactory.class.getName());
        try (var runtime = new TestPluginRuntime(extension)) {
            var registry = startRegistry(kit);
            assertEquals(1, JsonUnsupportedFactory.initialized);
            assertEquals(0, JsonUnsupportedFactory.disposed);
            assertThrows(IllegalArgumentException.class, () -> new AgentToolInputContract.Factory(ToolJsonConfiguration.createJsonMapper()).forType(UnsupportedArguments.class));
            assertTrue(registry.findTool("java_only").isPresent());
            kit.dispose();
            assertEquals(1, JsonUnsupportedFactory.disposed);
        }
    }

    @Test
    public void secondHookCannotReplaceTheInstalledRegistry() throws Exception {
        var kit = editorKit();
        var extension = TestPluginRuntime.extension("test.identity", TestFactory.class.getName());
        try (var runtime = new TestPluginRuntime(extension)) {
            var registry = startRegistry(kit);
            var duplicate = (AgentToolRegistry) new EditorKitHookPluginImpl(
                    TestPluginRuntime.extension(AgentToolRegistry.ID, AgentToolRegistry.class.getName()), kit).newInstance();
            assertThrows(IllegalStateException.class, duplicate::initialise);
            assertSame(registry, AgentToolServices.getRegistry(kit));
            var tool = (TestTool) registry.findTool("test_tool").orElseThrow();
            duplicate.dispose();
            assertEquals(0, tool.disposed);
            kit.dispose();
            assertEquals(1, tool.disposed);
        }
    }

    @Test
    public void frameworkStartupInstallsOneRegistryUnderItsActualHookId() throws Exception {
        var kit = editorKit();
        var tool = TestPluginRuntime.extension("test.framework", TestFactory.class.getName());
        var hook = TestPluginRuntime.extension(AgentToolRegistry.ID, AgentToolRegistry.class.getName(), "OWLEditorKit");
        try (var runtime = new TestPluginRuntime(new IExtension[]{tool}, new IExtension[]{hook})) {
            Initializers.loadEditorKitHooks(kit);
            var registry = AgentToolServices.getRegistry(kit);
            var instance = (TestTool) registry.findTool("test_tool").orElseThrow();
            assertTrue(instance.initialized);
            assertSame(registry, kit.get(hook.getUniqueIdentifier()));
            verify(kit, times(2)).put(eq(AgentToolRegistry.ID), same(registry));
            verify(kit, times(2)).put(any(), any());
            kit.dispose();
            assertEquals(1, instance.disposed);
        }
    }

    @Test
    public void failedHookSetupDoesNotExposeOrRecreateARegistry() throws Exception {
        var kit = editorKit();
        doThrow(new IllegalStateException("Cannot publish registry")).when(kit).put(eq(AgentToolRegistry.ID), any());
        var extension = TestPluginRuntime.extension(AgentToolRegistry.ID, AgentToolRegistry.class.getName());
        try (var runtime = new TestPluginRuntime()) {
            var registry = (AgentToolRegistry) new EditorKitHookPluginImpl(extension, kit).newInstance();
            assertThrows(IllegalStateException.class, registry::initialise);
            assertThrows(IllegalStateException.class, registry::initialise);
            assertThrows(IllegalStateException.class, () -> AgentToolServices.getRegistry(kit));
            verify(kit).put(eq(AgentToolRegistry.ID), same(registry));
        }
    }

    @Test
    public void noArgumentHookCannotRegisterBeforeContextSetup() {
        var registry = new AgentToolRegistry();
        assertThrows(NullPointerException.class, registry::initialise);
        assertThrows(IllegalStateException.class, () -> registry.register(null));
        registry.dispose();
    }

    @Test
    public void malformedContributionDoesNotPreventLoadingValidTool() throws Exception {
        var invalid = TestPluginRuntime.extension("test.invalid", NotAFactory.class.getName());
        var valid = TestPluginRuntime.extension("test.valid", TestFactory.class.getName());
        try (var runtime = new TestPluginRuntime(invalid, valid)) {
            var registry = startRegistry(editorKit());
            assertEquals(1, registry.listTools().size());
            assertEquals("test_tool", registry.listTools().getFirst());
            registry.dispose();
        }
    }
}
