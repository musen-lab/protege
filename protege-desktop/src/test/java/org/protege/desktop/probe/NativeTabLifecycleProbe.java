package org.protege.desktop.probe;

import org.protege.ai.core.AgentToolRegistry;
import org.protege.ai.core.plugin.AgentToolPluginLoader;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.settings.ModelConnectionSettings;
import org.protege.editor.core.ProtegeManager;
import org.protege.editor.core.ui.tabbedpane.WorkspaceTabCloseHandler;
import org.protege.editor.core.ui.workspace.*;
import org.protege.editor.core.ui.workspace.tabs.TabsMenuAction;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.OWLModelManagerImpl;
import org.protege.editor.owl.model.OWLWorkspace;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.protege.editor.owl.model.selection.OWLSelectionModelImpl;
import org.protege.editor.owl.ui.OWLWorkspaceViewsTab;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;
import org.semanticweb.owlapi.model.OWLOntologyID;

import javax.swing.*;
import java.awt.*;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Real packaged plugin discovery/restore/initialise/select/close. Only persistence and editor/model boundaries are fakes. */
public final class NativeTabLifecycleProbe {
    private static final String CHAT = "org.protege.ai.chat.OntologyChatTab";
    private static final String OWL = "org.protege.editor.owl.OWLOntologyTab";

    public static void run(KitRuntimeProbe.MemoryPreferencesManager memory, String endpoint) throws Exception {
        var settings = ModelConnectionSettings.application();
        var ontologyManager = OWLManager.createOWLOntologyManager();
        var ontology = ontologyManager.createOntology();
        var active = new AtomicReference<OWLOntology>();
        var modelListeners = new ArrayList<OWLModelManagerListener>();
        var axiomListeners = new ArrayList<OWLOntologyChangeListener>();
        var objects = new HashMap<Object, Object>();
        OWLModelManager model = (OWLModelManager) Proxy.newProxyInstance(OWLModelManager.class.getClassLoader(),
                new Class<?>[]{OWLModelManager.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getActiveOntology": return active.get();
                        case "getOntologies": return ontologyManager.getOntologies();
                        case "get": return objects.get(args[0]);
                        case "put": objects.put(args[0], args[1]); return null;
                        case "addListener": checkEdt(); modelListeners.add((OWLModelManagerListener) args[0]); return null;
                        case "removeListener": checkEdt(); require(modelListeners.remove(args[0]), "Remove owned model listener once"); return null;
                        case "addOntologyChangeListener": checkEdt(); axiomListeners.add((OWLOntologyChangeListener) args[0]); return null;
                        case "removeOntologyChangeListener": checkEdt(); require(axiomListeners.remove(args[0]), "Remove owned axiom listener once"); return null;
                        default: throw new AssertionError("Unexpected model operation: " + method.getName());
                    }
                });
        var editor = (OWLEditorKit) allocate(OWLEditorKit.class);
        set(OWLEditorKit.class, editor, "modelManager", model);
        // The native OWL tab needs the selection/provider boundary, not the rest of a GUI editor startup.
        var owlWorkspace = (OWLWorkspace) allocate(OWLWorkspace.class);
        set(OWLWorkspace.class, owlWorkspace, "owlSelectionModel", new OWLSelectionModelImpl());
        set(OWLWorkspace.class, owlWorkspace, "entityDisplayProviders", new ArrayList<>());
        set(OWLEditorKit.class, editor, "workspace", owlWorkspace);
        var registry = new AgentToolRegistry(new AgentToolPluginLoader(editor).getPlugins());
        objects.put(AgentToolRegistry.ID, registry);
        require(registry.listTools().size() == 3, "Real registered tool catalog for active-ontology chat");
        try {
            // Saved old ID AND real native OWL contribution: no settings, then configured/no ontology, then active ontology.
            for (int scenario = 0; scenario < 3; scenario++) {
                if (scenario == 0 || scenario == 2) active.set(ontology);
                if (scenario == 1) {
                    active.set(null);
                    settings.apply(new ModelConnectionOptions(endpoint, "local-only", 30, null), new char[0]);
                }
                for (boolean menu : new boolean[]{false, true}) {
                    var workspace = new AtomicReference<NativeWorkspace>();
                    SwingUtilities.invokeAndWait(() -> {
                        workspace.set(new NativeWorkspace());
                        workspace.get().setup(editor);
                    });
                    var w = workspace.get();
                    memory.getApplicationPreferences("tabs").putStringList("visible_tabs", List.of(CHAT, OWL));
                    if (menu) {
                        SwingUtilities.invokeAndWait(() -> {
                            clickNativeTabsMenu(w, CHAT);
                            clickNativeTabsMenu(w, OWL);
                        });
                    } else {
                        restoreUnderStartupLock(w);
                    }
                    int expectedScenario = scenario;
                    SwingUtilities.invokeAndWait(() -> {
                        require(w.getTabCount() == 2 && w.getWorkspaceTabs().size() == 2, "Exactly two real restored tabs");
                        var chat = w.getWorkspaceTab(CHAT);
                        require(chat != null && chat.getClass().getName().equals("org.protege.ai.kit.ui.chat.OntologyChatTab"), "Real kit tab");
                        w.setSelectedTab(chat);
                        require(w.getSelectedTab() == chat, "Selected original chat identity");
                        require(!hasErrorPanel(chat), "No initialisation error panel");
                        if (expectedScenario == 0) require(labelContains(chat, "Configure the API URL"), "Unconfigured notice");
                        if (expectedScenario == 1) {
                            require(labelContains(chat, "Open an ontology to start chatting."), "No-ontology notice");
                            require(!button(chat, "Send").isEnabled() && !button(chat, "Reset chat").isEnabled(), "No-ontology controls disabled");
                        }
                        if (expectedScenario == 2) require(find(chat, JButton.class) != null && labelContains(chat, "New conversation"), "Ready with real tool registry");
                        var nativeTab = w.getWorkspaceTab(OWL);
                        require(nativeTab instanceof OWLWorkspaceViewsTab, "Real known native OWL tab implementation");
                        require(((OWLWorkspaceViewsTab) nativeTab).getViewsPane() != null, "Native OWL initialise completed");
                        require(!hasErrorPanel(nativeTab), "Native tab success control");
                        w.setSelectedTab(nativeTab);
                        require(w.getSelectedTab() == nativeTab, "Native selected-tab lookup");
                        new TabbedWorkspaceStateManager(w).save();
                        require(new TabbedWorkspaceStateManager().getTabs().containsAll(List.of(CHAT, OWL)), "Save both tracked IDs");
                        closeAll(w);
                        require(modelListeners.isEmpty() && axiomListeners.isEmpty(), "Chat listeners detached after native close");
                        new TabbedWorkspaceStateManager(w).save();
                        require(new TabbedWorkspaceStateManager().getTabs().isEmpty(), "No ghost saved tab entries");
                        // Menu reopen after close uses real plugin discovery and new native tab instances.
                        clickNativeTabsMenu(w, CHAT);
                        var reopened = w.getWorkspaceTab(CHAT);
                        require(reopened != null && reopened != chat && w.getSelectedTab() == reopened, "Reopen creates selectable fresh tab");
                        clickNativeTabsMenu(w, CHAT); // The native menu's own remove/dispose path also remains valid.
                        require(w.getTabCount() == 0 && w.getWorkspaceTabs().isEmpty(), "Menu toggle closes original tab");
                        require(modelListeners.isEmpty() && axiomListeners.isEmpty(), "Menu close detaches chat listeners");
                    });
                }
            }
            verifyRealModelLifecycle();
            verifyDisposalBeforeDeferredSetup(memory, editor);
            require(modelListeners.isEmpty() && axiomListeners.isEmpty(), "Cancelled native restore installs no model listeners");
        } finally {
            SwingUtilities.invokeAndWait(registry::dispose);
            ontologyManager.removeOntology(ontology);
        }
    }

    private static void verifyRealModelLifecycle() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var model = new OWLModelManagerImpl();
            var workspace = new NativeWorkspace();
            try {
                var editor = (OWLEditorKit) allocate(OWLEditorKit.class);
                set(OWLEditorKit.class, editor, "modelManager", model);
                var registry = new AgentToolRegistry(new AgentToolPluginLoader(editor).getPlugins());
                editor.put(AgentToolRegistry.ID, registry);
                try {
                    require(model.getActiveOntology() == null && model.getOntologies().isEmpty(), "Actual fresh editor model has no document");
                    workspace.setup(editor);
                    clickNativeTabsMenu(workspace, CHAT);
                    var tab = workspace.getWorkspaceTab(CHAT);
                    require(labelContains(tab, "Open an ontology to start chatting."), "Actual model no-document notice");
                    require(!button(tab, "Send").isEnabled() && !button(tab, "Reset chat").isEnabled(), "Actual model disables fresh actions");
                    var ontology = model.createNewOntology(new OWLOntologyID(), null);
                    require(ontology.getAxiomCount() == 0 && model.getOntologies().contains(ontology), "Valid empty managed ontology");
                    require(button(tab, "Send").isEnabled() && !button(tab, "Reset chat").isEnabled(), "Actual create/active events enable Send, not fresh Reset");
                    require(!model.removeOntology(ontology), "Host does not unload its active/last ontology in place");
                    var send = button(tab, "Send");
                    var reset = button(tab, "Reset chat");
                    closeAll(workspace); // Closing the document window owns tab/session disposal.
                    require(!send.isEnabled() && !reset.isEnabled(), "Actual close disables actions");
                } finally { registry.dispose(); }
            } catch (Exception e) { throw new AssertionError(e); }
            finally { workspace.dispose(); model.dispose(); }
        });
    }

    private static JButton button(Container root, String text) {
        JButton found = findButton(root, text);
        if (found == null) throw new AssertionError("Missing button " + text);
        return found;
    }

    private static JButton findButton(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && text.equals(button.getText())) return button;
            if (child instanceof Container container) {
                JButton found = findButton(container, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void restoreUnderStartupLock(NativeWorkspace workspace) throws Exception {
        // This is the actual monitor held by createAndSetupNewEditorKit during OWLEditorKit's workspace.initialise.
        var manager = ProtegeManager.getInstance();
        var edtAboutToAcquire = new CountDownLatch(1);
        var restored = new CountDownLatch(1);
        var error = new AtomicReference<Throwable>();
        var dispatcher = new Thread(() -> {
            synchronized (manager) {
                SwingUtilities.invokeLater(() -> {
                    edtAboutToAcquire.countDown();
                    synchronized (manager) { /* queued native actions may need the startup monitor */ }
                });
                try {
                    require(edtAboutToAcquire.await(3, TimeUnit.SECONDS), "EDT reached lock counterfactual");
                    workspace.initialise();
                    restored.countDown();
                } catch (Throwable e) { error.set(e); }
            }
        }, "FelixDispatchQueue-lifecycle-regression");
        dispatcher.setDaemon(true);
        dispatcher.start();
        boolean completed = restored.await(3, TimeUnit.SECONDS);
        if (!completed) dispatcher.interrupt(); // Releases a counterfactual invokeAndWait, so the test cannot wedge EDT.
        dispatcher.join(3000);
        require(completed, "Restore must return under startup lock without waiting for EDT (invokeAndWait deadlocks)");
        require(error.get() == null, "Dispatcher failed: " + error.get());
        SwingUtilities.invokeAndWait(() -> {}); // Deferred setup completed after monitor release.
    }

    private static void verifyDisposalBeforeDeferredSetup(KitRuntimeProbe.MemoryPreferencesManager memory, OWLEditorKit editor) throws Exception {
        var workspace = new AtomicReference<NativeWorkspace>();
        SwingUtilities.invokeAndWait(() -> {
            workspace.set(new NativeWorkspace()); workspace.get().setup(editor);
        });
        var w = workspace.get();
        memory.getApplicationPreferences("tabs").putStringList("visible_tabs", List.of(CHAT));
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var original = new AtomicReference<WorkspaceTab>();
        var failure = new AtomicReference<Throwable>();
        SwingUtilities.invokeLater(() -> {
            entered.countDown();
            try { require(release.await(5, TimeUnit.SECONDS), "Release pending-init disposal fixture"); }
            catch (InterruptedException e) { throw new AssertionError(e); }
        });
        require(entered.await(3, TimeUnit.SECONDS), "EDT blocked before native restore");
        var dispatcher = new Thread(() -> {
            try {
                w.initialise();
                original.set(w.getWorkspaceTab(CHAT));
                w.dispose(); // Real native workspace shutdown, on the host's non-EDT entry point.
                original.get().dispose(); // Repeated tab disposal is harmless even before queued cleanup.
            } catch (Throwable e) { failure.set(e); }
        }, "FelixDispatchQueue-disposal-regression");
        dispatcher.setDaemon(true);
        try {
            dispatcher.start(); dispatcher.join(2000);
            if (dispatcher.isAlive()) dispatcher.interrupt();
            require(!dispatcher.isAlive(), "Native disposal must not wait for pending EDT setup");
            require(failure.get() == null, "Native disposal failure: " + failure.get());
        } finally { release.countDown(); }
        SwingUtilities.invokeAndWait(() -> {
            require(w.getTabCount() == 0 && w.getWorkspaceTabs().isEmpty(), "Disposed native workspace has no tabs");
            require(original.get() != null && original.get().getComponentCount() == 0, "Cancelled setup never constructs chat presentation");
            require(new TabbedWorkspaceStateManager().getTabs().equals(List.of(CHAT)), "Workspace shutdown preserves intentional saved restore ID");
        });
    }

    private static void clickNativeTabsMenu(NativeWorkspace workspace, String id) {
        var plugin = workspace.getOrderedPlugins().stream().filter(p -> p.getId().equals(id)).findFirst().orElseThrow();
        var menu = new JMenu("Tabs");
        new NativeTabsMenu(workspace).rebuildChildMenuItems(menu);
        for (int i = 0; i < menu.getItemCount(); i++) {
            if (menu.getItem(i).getText().equals(plugin.getLabel())) {
                menu.getItem(i).doClick(0);
                return;
            }
        }
        throw new AssertionError("Missing native tab menu item: " + id);
    }

    public static final class NativeTabsMenu extends TabsMenuAction {
        private final NativeWorkspace workspace;
        NativeTabsMenu(NativeWorkspace workspace) { this.workspace = workspace; }
        @Override protected Workspace getWorkspace() { return workspace; }
    }

    private static void closeAll(NativeWorkspace w) {
        var pane = find(w, JTabbedPane.class);
        while (w.getTabCount() > 0) new WorkspaceTabCloseHandler().handleCloseTab(0, pane);
        require(w.getWorkspaceTabs().isEmpty(), "Tracked and visible tabs both removed");
    }

    public static final class NativeWorkspace extends TabbedWorkspace {
        public WorkspaceTab createWorkspaceTab(String name) { throw new UnsupportedOperationException(); }
        public Optional<JComponent> getStatusArea() { return Optional.empty(); }
    }

    private static Object allocate(Class<?> type) throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe", true, ClassLoader.getPlatformClassLoader());
        var field = unsafe.getDeclaredField("theUnsafe"); field.setAccessible(true);
        return unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type);
    }
    private static void set(Class<?> type, Object object, String name, Object value) throws Exception {
        var field = type.getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    private static <T extends Component> T find(Container root, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) return type.cast(child);
            if (child instanceof Container container) { T found = find(container, type); if (found != null) return found; }
        }
        return null;
    }
    private static boolean hasErrorPanel(Container root) {
        for (Component child : root.getComponents()) {
            if (child.getClass().getName().equals("org.protege.editor.core.ui.util.ComponentExceptionPanel")) return true;
            if (child instanceof Container container && hasErrorPanel(container)) return true;
        }
        return false;
    }
    private static boolean labelContains(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JLabel label && label.getText() != null && label.getText().contains(text)) return true;
            if (child instanceof Container container && labelContains(container, text)) return true;
        }
        return false;
    }
    private static void checkEdt() { require(SwingUtilities.isEventDispatchThread(), "Chat listener ownership belongs to EDT"); }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
