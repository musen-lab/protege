package org.protege.ai.core;

import org.eclipse.core.runtime.IExtension;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.protege.editor.core.Disposable;
import org.protege.editor.core.editorkit.Initializers;
import org.protege.editor.core.editorkit.plugin.EditorKitHookPluginImpl;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.apibinding.OWLManager;

import java.util.HashMap;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class AgentToolPluginTest {
    private OWLEditorKit editorKit() {
        var kit = mock(OWLEditorKit.class);
        when(kit.getId()).thenReturn("OWLEditorKit");
        var manager = mock(OWLModelManager.class);
        when(kit.getOWLModelManager()).thenReturn(manager);
        when(manager.getOWLDataFactory()).thenReturn(OWLManager.getOWLDataFactory());
        Map<Object, Disposable> objects = new HashMap<>();
        when(kit.get(any())).thenAnswer(call -> objects.get(call.getArgument(0)));
        doAnswer(call -> { objects.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(kit).put(any(), any());
        doAnswer(call -> {
            for (Disposable object : objects.values()) { object.dispose(); }
            objects.clear();
            return null;
        }).when(kit).dispose();
        return kit;
    }

    // Follow Initializers: construct/setup the hook, initialize it, then store it by extension ID.
    private AgentToolRegistry startRegistry(OWLEditorKit kit) throws Exception {
        var extension = TestPluginRuntime.extension(AgentToolRegistry.ID, AgentToolRegistry.class.getName());
        var hook = new EditorKitHookPluginImpl(extension, kit).newInstance();
        hook.initialise();
        kit.put(extension.getUniqueIdentifier(), hook);
        return (AgentToolRegistry) hook;
    }

    // No no-argument constructor or setup method: all required collaborators are final.
    public static class TestTool implements AgentTool<String, String> {
        final OWLEditorKit kit;
        final UnaryOperator<String> action;
        boolean initialized;
        int disposed;
        TestTool(OWLEditorKit kit, UnaryOperator<String> action) { this.kit = kit; this.action = action; }
        public String getName() { return "test_tool"; }
        public String getDescription() { return "Test tool"; }
        public Class<String> getInputType() { return String.class; }
        public Class<String> getOutputType() { return String.class; }
        public void initialise() { assertNotNull(kit); assertNotNull(action); initialized = true; }
        public String execute(String input) { return action.apply(input); }
        public void dispose() { disposed++; }
    }

    public static class TestFactory implements AgentToolFactory<String, String> {
        static int constructed;
        public TestFactory() { constructed++; }
        public AgentTool<String, String> createTool(OWLEditorKit kit) {
            return new TestTool(kit, String::trim);
        }
    }

    public static class NullFactory implements AgentToolFactory<String, String> {
        public AgentTool<String, String> createTool(OWLEditorKit kit) { return null; }
    }

    public static class ThrowingFactory implements AgentToolFactory<String, String> {
        public AgentTool<String, String> createTool(OWLEditorKit kit) throws Exception {
            throw new Exception("Dependency unavailable");
        }
    }

    public static class InvalidToolFactory implements AgentToolFactory<String, String> {
        static TestTool instance;
        public AgentTool<String, String> createTool(OWLEditorKit kit) {
            instance = new TestTool(kit, String::trim) {
                public String getDescription() { return " "; }
            };
            return instance;
        }
    }

    public static class ReentrantFactory implements AgentToolFactory<String, String> {
        static AgentToolRegistry fromFactory;
        static AgentToolRegistry fromInitialise;
        static AgentToolJsonService companion;

        public AgentTool<String, String> createTool(OWLEditorKit kit) {
            fromFactory = AgentToolServices.getRegistry(kit);
            companion = (AgentToolJsonService) AgentToolServices.getJsonTools(kit);
            return new TestTool(kit, String::trim) {
                public void initialise() {
                    super.initialise();
                    fromInitialise = AgentToolServices.getRegistry(kit);
                    assertTrue(fromInitialise.findTool(getName()).isEmpty());
                    assertTrue(companion.registry().findTool(getName()).isEmpty());
                }
            };
        }
    }

    public static class SchemaRejectedFactory implements AgentToolFactory<Object, String> {
        static int initialized;
        static int disposed;
        public AgentTool<Object, String> createTool(OWLEditorKit kit) {
            return new AgentTool<>() {
                public String getName() { return "invalid_schema"; }
                public String getDescription() { return "Unsupported object input"; }
                public Class<Object> getInputType() { return Object.class; }
                public Class<String> getOutputType() { return String.class; }
                public String execute(Object input) { throw new AssertionError("Must not execute"); }
                public void initialise() { initialized++; }
                public void dispose() { disposed++; }
            };
        }
    }

    public static class NotAFactory {}

    public static class MissingConstructorFactory extends TestFactory {
        public MissingConstructorFactory(String ignored) {}
    }

    @Test
    public void loaderCachesFactoryButCreatesFreshConfiguredUninitializedTools() throws Exception {
        TestFactory.constructed = 0;
        var extension = TestPluginRuntime.extension("test.factory", TestFactory.class.getName());
        var kit = editorKit();
        try (var runtime = new TestPluginRuntime(extension)) {
            var plugin = new AgentToolPlugin<String, String>(extension, kit);
            assertEquals("test.factory", plugin.getId());
            var first = (TestTool) plugin.newInstance();
            var second = (TestTool) plugin.newInstance();
            assertEquals(1, TestFactory.constructed);
            assertNotSame(first, second);
            assertSame(kit, first.kit);
            assertSame(kit, second.kit);
            assertFalse(first.initialized);
            assertFalse(second.initialized);
            assertEquals("hello", first.execute(" hello "));
            first.dispose();
            second.dispose();
        }
    }

    @Test
    public void creationFailuresPreserveCauseAndDoNotPublishTools() throws Exception {
        for (Class<?> factory : new Class<?>[] { NullFactory.class, ThrowingFactory.class }) {
            var extension = TestPluginRuntime.extension("test.failure", factory.getName());
            try (var runtime = new TestPluginRuntime(extension)) {
                var plugin = new AgentToolPlugin<String, String>(extension, editorKit());
                var failure = assertThrows(IllegalStateException.class, plugin::newInstance);
                assertNotNull(failure.getCause());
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
        for (String type : new String[] { NotAFactory.class.getName(), " ", MissingConstructorFactory.class.getName() }) {
            var extension = TestPluginRuntime.extension("test.invalid", type);
            try (var runtime = new TestPluginRuntime(extension)) {
                var plugin = new AgentToolPlugin<String, String>(extension, editorKit());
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
            assertNotSame(first, second);
            var firstTool = (TestTool) first.findTool("test_tool").orElseThrow();
            var secondTool = (TestTool) second.findTool("test_tool").orElseThrow();
            assertNotSame(firstTool, secondTool);
            assertSame(firstKit, firstTool.kit);
            assertSame(secondKit, secondTool.kit);
            assertTrue(firstTool.initialized);
            assertTrue(secondTool.initialized);
            var jsonTools = (AgentToolJsonService) AgentToolServices.getJsonTools(firstKit);
            assertSame(first, jsonTools.registry());
            jsonTools.dispose(); // A borrowed JSON companion does not close its registry hook.
            assertFalse(first.listTools().isEmpty());
            verify(firstKit, times(2)).put(eq(AgentToolRegistry.ID), same(first));
            firstKit.dispose();
            assertTrue(first.listTools().isEmpty());
            assertEquals(1, firstTool.disposed);
            assertEquals(0, secondTool.disposed);
            assertFalse(second.listTools().isEmpty());
            secondKit.dispose();
            assertTrue(second.listTools().isEmpty());
            assertEquals(1, secondTool.disposed);
            assertEquals("[]", jsonTools.exportDefinitions());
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
            assertThrows(IllegalStateException.class, () -> AgentToolServices.getJsonTools(kit));
            verify(kit, never()).put(any(), any());
            assertEquals(0, TestFactory.constructed);
            var registry = startRegistry(kit);
            assertEquals(1, TestFactory.constructed);
            assertEquals(1, registry.listTools().size()); // Loaded without any agent/getter interaction.
            var tool = (TestTool) registry.findTool("test_tool").orElseThrow();
            assertTrue(AgentToolServices.getJsonTools(kit).findSchemas("test_tool").isPresent());
            registry.initialise();
            assertEquals(1, TestFactory.constructed);
            assertSame(tool, registry.findTool("test_tool").orElseThrow());
            registry.dispose();
            assertThrows(IllegalStateException.class, () -> AgentToolServices.getRegistry(kit));
            assertThrows(IllegalStateException.class, () -> AgentToolServices.getJsonTools(kit));
            assertEquals(1, TestFactory.constructed);
            kit.dispose();
            assertEquals(1, tool.disposed);
        }
    }

    @Test
    public void toolStartupCallbacksFindTheSamePublishedRegistryAndCompanion() throws Exception {
        var kit = editorKit();
        var extension = TestPluginRuntime.extension("test.reentrant", ReentrantFactory.class.getName());
        try (var runtime = new TestPluginRuntime(extension)) {
            var registry = startRegistry(kit);
            assertSame(registry, ReentrantFactory.fromFactory);
            assertSame(registry, ReentrantFactory.fromInitialise);
            assertSame(registry, ReentrantFactory.companion.registry());
            assertSame(ReentrantFactory.companion, AgentToolServices.getJsonTools(kit));
            assertEquals(1, registry.listTools().size());
            kit.dispose();
        }
    }

    @Test
    public void hookValidatesJsonSchemasBeforeToolInitialization() throws Exception {
        SchemaRejectedFactory.initialized = 0;
        SchemaRejectedFactory.disposed = 0;
        var kit = editorKit();
        var extension = TestPluginRuntime.extension("test.schema", SchemaRejectedFactory.class.getName());
        try (var runtime = new TestPluginRuntime(extension)) {
            var registry = startRegistry(kit);
            assertTrue(registry.listTools().isEmpty());
            assertTrue(AgentToolServices.getJsonTools(kit).findSchemas("invalid_schema").isEmpty());
            assertEquals(0, SchemaRejectedFactory.initialized);
            assertEquals(1, SchemaRejectedFactory.disposed);
            kit.dispose();
            assertEquals(1, SchemaRejectedFactory.disposed);
        }
    }

    @Test
    public void secondHookCannotReplaceTheInstalledRegistry() throws Exception {
        var kit = editorKit();
        var extension = TestPluginRuntime.extension("test.identity", TestFactory.class.getName());
        try (var runtime = new TestPluginRuntime(extension)) {
            var registry = startRegistry(kit);
            var duplicate = (AgentToolRegistry) new EditorKitHookPluginImpl(
                    TestPluginRuntime.extension(AgentToolRegistry.ID, AgentToolRegistry.class.getName()), kit)
                    .newInstance();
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
            verify(kit, times(2)).put(any(), any()); // No second alias or independently owned JSON service.
            kit.dispose();
            assertEquals(1, instance.disposed);
        }
    }

    @Test
    public void failedHookSetupDoesNotExposeOrRecreateARegistry() throws Exception {
        var kit = editorKit();
        when(kit.getOWLModelManager().getOWLDataFactory()).thenReturn(null);
        var extension = TestPluginRuntime.extension(AgentToolRegistry.ID, AgentToolRegistry.class.getName());
        try (var runtime = new TestPluginRuntime()) {
            var registry = (AgentToolRegistry) new EditorKitHookPluginImpl(extension, kit).newInstance();
            assertThrows(NullPointerException.class, registry::initialise);
            assertThrows(IllegalStateException.class, registry::initialise);
            assertThrows(IllegalStateException.class, () -> AgentToolServices.getRegistry(kit));
            verify(kit, never()).put(any(), any());
        }
    }

    @Test
    public void noArgumentHookCannotRegisterBeforeContextAndJsonSetup() {
        var registry = new AgentToolRegistry();
        assertThrows(NullPointerException.class, registry::initialise);
        assertThrows(IllegalStateException.class, () -> registry.register(null));
        assertTrue(registry.listTools().isEmpty());
        registry.dispose();
    }

    @Test
    public void malformedContributionDoesNotPreventLoadingValidTool() throws Exception {
        var invalid = TestPluginRuntime.extension("test.invalid", NotAFactory.class.getName());
        var valid = TestPluginRuntime.extension("test.valid", TestFactory.class.getName());
        try (var runtime = new TestPluginRuntime(invalid, valid)) {
            var registry = startRegistry(editorKit());
            assertEquals(1, registry.listTools().size());
            assertEquals("test_tool", registry.listTools().getFirst().getName());
            registry.dispose();
        }
    }
}
