package org.protege.desktop.probe;

import org.eclipse.core.runtime.IExtension;
import org.eclipse.core.runtime.IExtensionRegistry;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.FrameworkUtil;
import org.protege.ai.api.AgentTool;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.ai.core.plugin.AgentToolPluginLoader;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.settings.ModelConnectionSettings;
import org.protege.editor.core.plugin.ExtensionInstantiator;
import org.protege.editor.core.plugin.PluginUtilities;
import org.protege.editor.core.prefs.Preferences;
import org.protege.editor.core.prefs.PreferencesManager;
import org.protege.editor.core.ui.preferences.PreferencesPanel;
import org.protege.editor.core.ui.preferences.PreferencesPanelPluginJPFImpl;
import org.protege.editor.core.ui.workspace.TabbedWorkspaceStateManager;
import org.protege.editor.core.ui.workspace.WorkspaceTab;
import org.protege.editor.core.ui.workspace.WorkspaceTabPluginJPFImpl;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;

import javax.swing.SwingUtilities;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Runs inside a real packaged Felix graph; never launches an editor or contacts a non-loopback endpoint. */
public final class KitRuntimeProbe {
    public static String run(BundleContext context, Bundle consumerBundle, Bundle modelConsumerBundle) throws Exception {
        var managerField = PreferencesManager.class.getDeclaredField("instance");
        managerField.setAccessible(true);
        Object previousManager = managerField.get(null);
        var memory = new MemoryPreferencesManager();
        managerField.set(null, memory);
        PluginUtilities.getInstance().initialise(context);
        try {
            var reference = context.getServiceReference(IExtensionRegistry.class);
            require(reference != null, "Real Equinox registry service unavailable");
            var registry = context.getService(reference);
            try {
                Bundle kit = PluginUtilities.getInstance().getBundle(registry.getExtension("org.protege.ai.chat.OntologyChatTab"));
                require(kit != null && kit.getSymbolicName().equals("org.protege.ai.kit"), "Tab contributor must be kit");
                var tools = contributions(registry, "org.protege.ai.core.AgentTool");
                var tabs = contributions(registry, "org.protege.editor.core.application.WorkspaceTab");
                var preferences = contributions(registry, "org.protege.editor.core.application.preferencespanel");
                require(tools.size() == 3 && tabs.size() == 1 && preferences.size() == 2, "Exactly six kit contributions");
                require(Set.copyOf(preferences.stream().map(IExtension::getUniqueIdentifier).toList()).equals(
                        Set.of("org.protege.ai.kit.ChatPreferences", "org.protege.ai.kit.AgentToolsPreferences")),
                        "Exactly one registration for each kit preferences panel");
                var modelPreferences = preferences.stream()
                        .filter(extension -> extension.getUniqueIdentifier().equals("org.protege.ai.kit.ChatPreferences"))
                        .findFirst().orElseThrow();
                for (IExtension extension : concat(tools, tabs, preferences)) {
                    var instance = new AtomicReference<Object>();
                    SwingUtilities.invokeAndWait(() -> {
                        try { instance.set(new ExtensionInstantiator<>(extension).instantiate()); }
                        catch (Exception e) { throw new AssertionError(e); }
                    });
                    Object contribution = instance.get();
                    require(FrameworkUtil.getBundle(contribution.getClass()) == kit, "Contribution must use its OSGi classloader");
                    String parent = registry.getExtensionPoint(extension.getExtensionPointUniqueIdentifier()).getContributor().getName();
                    require(parent.equals(extension.getExtensionPointUniqueIdentifier().endsWith("AgentTool")
                            ? "org.protege.ai.core" : "org.protege.editor.core.application"), "Correct extension parent");
                    if (contribution instanceof PreferencesPanel panel) SwingUtilities.invokeAndWait(() -> dispose(panel));
                    if (contribution instanceof WorkspaceTab tab) SwingUtilities.invokeAndWait(() -> dispose(tab));
                }
                NativeTabLifecycleProbe.run(memory, context.getProperty("test.model.endpoint"));
                verifySettings(memory, consumerBundle);
                verifyNativePlugins(memory, tabs.getFirst(), modelPreferences);
                String toolProof = verifyRegisteredTools(modelConsumerBundle);
                Class<?> modelConsumer = modelConsumerBundle.loadClass("org.protege.desktop.consumer.ModelClientConsumer");
                require(FrameworkUtil.getBundle(modelConsumer) == modelConsumerBundle, "Model consumer must use its separate bundle");
                Object clientProof = modelConsumer.getMethod("run", String.class)
                        .invoke(null, context.getProperty("test.consumer.endpoint"));
                return "6 contributions; real saved-tab restore/menu/initialise/select/close and startup-lock regression; shared exported settings consumer; 3 registered tools executed; " + toolProof + "; " + clientProof;
            } finally { context.ungetService(reference); }
        } finally {
            PluginUtilities.getInstance().dispose();
            managerField.set(null, previousManager);
        }
    }

    private static void verifySettings(MemoryPreferencesManager memory, Bundle consumerBundle) throws Exception {
        Class<?> type = consumerBundle.loadClass("org.protege.desktop.consumer.SettingsConsumer");
        require(FrameworkUtil.getBundle(type) == consumerBundle, "Consumer must load from its separate bundle");
        Object first = type.getConstructor().newInstance(), second = type.getConstructor().newInstance();
        var settings = ModelConnectionSettings.application();
        require(type.getMethod("settings").invoke(first) == settings && type.getMethod("settings").invoke(second) == settings,
                "Third-party plugins must acquire the actual shared application instance");
        require(memory.nodes.containsKey("org.protege.ai.chat/connection"), "Original preferences identity retained");
        require(settings.values().timeoutSeconds() == 30 && settings.values().temperature() == null, "Existing public defaults");
        var options = new ModelConnectionOptions("http://127.0.0.1:9/v1/chat/completions", "local-only", 30, null);
        long originalRevision = settings.revision();
        var events = new AtomicInteger();
        var applyingThread = Thread.currentThread();
        Runnable changed = () -> {
            require(Thread.currentThread() == applyingThread, "Callbacks run on applying thread");
            require(settings.revision() == originalRevision + events.get() + 1, "Publish revision before notification");
            require(settings.snapshot().model().equals("local-only"), "Publish snapshot before notification");
            events.incrementAndGet();
        };
        settings.addListener(changed);
        try {
            char[] key = "synthetic-session-only".toCharArray();
            settings.apply(options, key);
            Arrays.fill(key, 'x');
            char[] copy = settings.sessionKeyCopy(); Arrays.fill(copy, 'x');
            var snapshot = settings.snapshot();
            require(snapshot.apiKey().equals("synthetic-session-only"), "Credentials defensively copied");
            require(!snapshot.toString().contains("synthetic-session-only"), "Snapshot diagnostics redact credentials");
            require(snapshot.baseUrl().equals("http://127.0.0.1:9/v1/"), "Existing URL normalization");
            require(type.getMethod("configuration").invoke(first) != snapshot, "Independent immutable snapshots");
            type.getMethod("remember", String.class).invoke(first, "first private conversation");
            require(((List<?>) type.getMethod("history").invoke(second)).isEmpty(), "Sharing settings never shares histories");
            type.getMethod("close").invoke(first);
            type.getMethod("remember", String.class).invoke(second, "second private conversation");
            settings.apply(options, null);
            require(settings.snapshot().apiKey() == null && settings.sessionKeyCopy().length == 0, "Session key clears");
            require(snapshot.apiKey().equals("synthetic-session-only"), "Old snapshot remains immutable");
            require(((List<?>) type.getMethod("history").invoke(second)).isEmpty(), "Subscribed consumer invalidates only its history");
            require(((List<?>) type.getMethod("history").invoke(first)).size() == 1, "Disposed consumer unsubscribed");
            var persisted = memory.nodes.get("org.protege.ai.chat/connection");
            require(persisted.keySet().equals(Set.of("endpoint", "model", "timeoutSeconds", "useTemperature", "temperature")), "Persist only existing non-secret keys");
            require(!persisted.containsValue("synthetic-session-only"), "Never persist credentials");
            settings.removeListener(changed);
            settings.apply(options, new char[0]);
            require(events.get() == 2, "Unsubscribe stops notifications");
            require(settings.values().endpoint().equals("http://127.0.0.1:9/v1/"), "Canonical options shared");
        } finally {
            settings.removeListener(changed);
            type.getMethod("close").invoke(first); type.getMethod("close").invoke(second);
        }
    }

    private static void verifyNativePlugins(MemoryPreferencesManager memory, IExtension tabExtension, IExtension preferencesExtension) throws Exception {
        String saved = "org.protege.ai.chat.OntologyChatTab";
        memory.getApplicationPreferences("tabs").putStringList("visible_tabs", List.of(saved));
        var visible = new TabbedWorkspaceStateManager().getTabs();
        var tabPlugin = new WorkspaceTabPluginJPFImpl(null, tabExtension);
        require(visible.contains(tabPlugin.getId()), "Native saved-tab selection must find the one kit registration");
        var tab = new AtomicReference<WorkspaceTab>();
        var panel = new AtomicReference<PreferencesPanel>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                tab.set(tabPlugin.newInstance());
                require(tab.get().getId().equals(saved), "Native tab setup retains per-tab configuration identity");
                var plugin = new PreferencesPanelPluginJPFImpl(preferencesExtension, null);
                require(plugin.getLabel().equals("AI model settings"), "Native preferences label retained");
                panel.set(plugin.newInstance()); panel.get().initialise();
                panel.get().applyChanges(); // Unchanged draft; no network or writes.
            } catch (Exception e) { throw new AssertionError(e); }
            finally {
                if (panel.get() != null) dispose(panel.get());
                if (tab.get() != null) dispose(tab.get());
            }
        });
    }

    private static String verifyRegisteredTools(Bundle modelConsumerBundle) throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology();
        var factory = manager.getOWLDataFactory();
        var a = factory.getOWLClass(IRI.create("https://example.org/A"));
        var b = factory.getOWLClass(IRI.create("https://example.org/B"));
        manager.addAxiom(ontology, factory.getOWLDeclarationAxiom(a));
        manager.addAxiom(ontology, factory.getOWLSubClassOfAxiom(a, b));
        OWLModelManager model = (OWLModelManager) Proxy.newProxyInstance(OWLModelManager.class.getClassLoader(),
                new Class<?>[]{OWLModelManager.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("getActiveOntology")) return ontology;
                    throw new AssertionError("Unexpected model operation: " + method.getName());
                });
        // Only bypass the UI-heavy editor constructor in this headless fixture. Production factories/loaders are real.
        Class<?> unsafeType = Class.forName("sun.misc.Unsafe", true, ClassLoader.getPlatformClassLoader());
        var unsafeField = unsafeType.getDeclaredField("theUnsafe"); unsafeField.setAccessible(true);
        var editor = (OWLEditorKit) unsafeType.getMethod("allocateInstance", Class.class).invoke(unsafeField.get(null), OWLEditorKit.class);
        var modelField = OWLEditorKit.class.getDeclaredField("modelManager"); modelField.setAccessible(true); modelField.set(editor, model);
        var sources = new AgentToolPluginLoader(editor).getPlugins();
        require(sources.size() == 3, "Real extension loader finds three factories");
        var registry = new AgentToolRegistry(sources);
        try {
            require(Set.copyOf(registry.listTools()).equals(Set.of("findEntities", "listParentClasses", "listChildClasses")), "Existing capability lookup works");
            var json = ToolJsonConfiguration.createJsonMapper();
            var codec = new ToolJsonCodec(json.reader(), json.writer());
            for (String name : registry.listTools()) {
                var tool = registry.findTool(name).orElseThrow();
                String input = name.equals("findEntities") ? "{\"query\":\"example.org\"}" :
                        "{\"classIri\":\"https://example.org/" + (name.equals("listParentClasses") ? "A" : "B") + "\"}";
                var result = json.readTree(execute(tool, input, codec));
                require(result.path("entities").size() == (name.equals("findEntities") ? 2 : 1), "Real registered tool result: " + name);
            }
            Class<?> consumer = modelConsumerBundle.loadClass("org.protege.desktop.consumer.ModelClientConsumer");
            return (String) consumer.getMethod("verifyTools", org.protege.ai.api.ToolRegistry.class).invoke(null, registry);
        } finally { registry.dispose(); manager.removeOntology(ontology); }
    }

    private static <I extends Record> String execute(AgentTool<I> tool, String input, ToolJsonCodec codec) throws Exception {
        var contract = new AgentToolInputContractFactory(ToolJsonConfiguration.createJsonMapper()).forType(tool.getInputType());
        return tool.execute(new AgentToolInputProcessor(codec).process(input, contract));
    }

    private static List<IExtension> contributions(IExtensionRegistry registry, String point) {
        return Arrays.stream(registry.getExtensionPoint(point).getExtensions())
                .filter(e -> e.getContributor().getName().equals("org.protege.ai.kit")).toList();
    }
    @SafeVarargs private static List<IExtension> concat(List<IExtension>... lists) {
        var result = new ArrayList<IExtension>(); for (var list : lists) result.addAll(list); return result;
    }
    private static void dispose(org.protege.editor.core.plugin.ProtegePluginInstance plugin) {
        try { plugin.dispose(); } catch (Exception e) { throw new AssertionError(e); }
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    public static final class MemoryPreferencesManager extends PreferencesManager {
        final Map<String, Map<String, Object>> nodes = new HashMap<>();
        @Override public Preferences getApplicationPreferences(String id) { return node("application/" + id); }
        @Override public Preferences getApplicationPreferences(Class type) { return getApplicationPreferences(type.getName()); }
        @Override public Preferences getPreferencesForSet(String set, String id) { return node(set + "/" + id); }
        @Override public Preferences getPreferencesForSet(String set, Class type) { return getPreferencesForSet(set, type.getName()); }
        @Override public void resetPreferencesToFactorySettings() { throw new AssertionError("Must never reset user preferences"); }
        private Preferences node(String path) {
            var values = nodes.computeIfAbsent(path, ignored -> new HashMap<>());
            return (Preferences) Proxy.newProxyInstance(Preferences.class.getClassLoader(), new Class<?>[]{Preferences.class},
                    (proxy, method, args) -> {
                        if (method.getName().startsWith("put")) { values.put((String) args[0], args[1]); return null; }
                        if (method.getName().startsWith("get")) return values.getOrDefault(args[0], args[1]);
                        throw new AssertionError("Unexpected preferences operation: " + method.getName());
                    });
        }
    }
}
