package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import org.protege.ai.kit.ui.preferences.ModelConnectionSettingsFixture;
import org.protege.editor.core.ui.tabbedpane.WorkspaceTabCloseHandler;
import org.protege.editor.core.ui.workspace.TabbedWorkspace;
import org.protege.editor.core.ui.workspace.WorkspaceTab;
import org.protege.editor.core.ui.workspace.WorkspaceTabPlugin;
import org.protege.editor.owl.model.OWLModelManager;

import javax.swing.*;
import java.awt.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.settings.ModelConnectionSettings;
import static org.mockito.AdditionalAnswers.delegatesTo;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.protege.editor.owl.model.event.OWLModelManagerChangeEvent;
import org.protege.editor.owl.model.event.EventType;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.editor.owl.OWLEditorKit;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.IRI;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Exercises the native add/initialise/selection/close consumer, not just the tab constructor. */
public class ChatTabLifecycleTest {
    static class Workspace extends TabbedWorkspace {
        public WorkspaceTab createWorkspaceTab(String name) { throw new UnsupportedOperationException(); }
        public java.util.Optional<JComponent> getStatusArea() { return java.util.Optional.empty(); }
    }

    static <T extends Component> T find(Container root, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) return type.cast(child);
            if (child instanceof Container container) {
                T result = find(container, type);
                if (result != null) return result;
            }
        }
        return null;
    }

    @Test public void disposalBeforeQueuedSetupSkipsAllListenersAndPresentation() throws Exception {
        var model = mock(OWLModelManager.class);
        var settings = mock(ModelConnectionSettings.class, delegatesTo(ModelConnectionSettingsFixture.empty()));
        var tab = new OntologyChatTab(settings) {
            @Override public OWLModelManager getOWLModelManager() { return model; }
        };
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            entered.countDown();
            try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
            catch (InterruptedException e) { throw new AssertionError(e); }
        });
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        try {
            tab.initialise();
            tab.dispose(); tab.dispose();
        } finally { release.countDown(); }
        SwingUtilities.invokeAndWait(() -> assertEquals(0, tab.getComponentCount()));
        verifyNoInteractions(model);
        verify(settings, never()).addListener(any());
    }

    @Test public void changesDuringListenerRegistrationUseLatestSettingsAndNoPrematureRebuild() throws Exception {
        var model = mock(OWLModelManager.class);
        var active = new AtomicReference<OWLOntology>();
        when(model.getActiveOntology()).thenAnswer(call -> active.get());
        when(model.getOntologies()).thenAnswer(call -> active.get() == null ? java.util.Set.of() : java.util.Set.of(active.get()));
        var ontology = OWLManager.createOWLOntologyManager().createOntology();
        var factory = ontology.getOWLOntologyManager().getOWLDataFactory();
        ontology.getOWLOntologyManager().addAxiom(ontology, factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:chat:test"))));
        doAnswer(call -> {
            active.set(ontology);
            call.getArgument(0, OWLModelManagerListener.class).handleChange(
                    new OWLModelManagerChangeEvent(model, EventType.ACTIVE_ONTOLOGY_CHANGED));
            return null;
        }).when(model).addListener(any());
        var editor = mock(OWLEditorKit.class);
        var registry = new AgentToolRegistry(java.util.List.of());
        when(editor.get(AgentToolRegistry.ID)).thenReturn(registry);
        var realSettings = ModelConnectionSettingsFixture.empty();
        var settings = mock(ModelConnectionSettings.class, delegatesTo(realSettings));
        doAnswer(call -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            settings.apply(new ModelConnectionOptions("http://localhost/v1", "latest", 30, null), new char[0]);
            call.getArgument(0, Runnable.class).run();
            realSettings.addListener(call.getArgument(0));
            return null;
        }).when(settings).addListener(any());
        var tab = new OntologyChatTab(settings) {
            @Override public OWLModelManager getOWLModelManager() { return model; }
            @Override public OWLEditorKit getOWLEditorKit() { return editor; }
        };
        tab.initialise();
        SwingUtilities.invokeAndWait(() -> {
            assertNotNull(find(tab, OntologyChatPanel.class));
            assertTrue(labelsContain(tab, "New conversation"));
            tab.dispose(); tab.dispose();
        });
        verify(settings).removeListener(any());
        verify(model).removeListener(any());
        verify(model).removeOntologyChangeListener(any());
    }

    @Test public void partialSetupFailurePropagatesOnEdtAndIsEmbeddedWhenDeferredWithListenerCleanup() throws Exception {
        for (boolean edt : new boolean[]{true, false}) {
            var model = mock(OWLModelManager.class);
            var settings = mock(ModelConnectionSettings.class, delegatesTo(ModelConnectionSettingsFixture.empty()));
            var failure = new IllegalStateException("synthetic partial setup failure");
            doThrow(failure).when(model).addOntologyChangeListener(any());
            var tab = new OntologyChatTab(settings) {
                @Override public OWLModelManager getOWLModelManager() { return model; }
            };
            var workspace = new AtomicReference<Workspace>();
            SwingUtilities.invokeAndWait(() -> {
                workspace.set(new Workspace());
                var plugin = mock(WorkspaceTabPlugin.class);
                when(plugin.getId()).thenReturn("partial-chat");
                when(plugin.getLabel()).thenReturn("Partial chat");
                when(plugin.getWorkspace()).thenReturn(workspace.get());
                tab.setup(plugin);
            });
            if (edt) {
                SwingUtilities.invokeAndWait(() -> {
                    // Preserve synchronous propagation and cleanup. Native workspace
                    // handling of synchronous initializer failures is a separate legacy issue.
                    try {
                        tab.initialise();
                        fail("The original synchronous setup failure must propagate");
                    } catch (IllegalStateException e) {
                        assertSame(failure, e);
                    }
                    tab.dispose(); tab.dispose();
                });
            } else {
                workspace.get().addTab(tab);
                SwingUtilities.invokeAndWait(() -> {
                    assertSame(tab, workspace.get().getSelectedTab());
                    assertTrue(labelsContain(tab, "synthetic partial setup failure"));
                    new WorkspaceTabCloseHandler().handleCloseTab(0, find(workspace.get(), JTabbedPane.class));
                    tab.dispose();
                    assertTrue(workspace.get().getWorkspaceTabs().isEmpty());
                });
            }
            verify(model).removeListener(any());
            verify(model).removeOntologyChangeListener(any());
            verify(settings, never()).addListener(any());
        }
    }

    @Test public void disposalDuringSetupCleansEvenListenersInstalledAfterCancellation() throws Exception {
        var model = mock(OWLModelManager.class);
        var settings = mock(ModelConnectionSettings.class, delegatesTo(ModelConnectionSettingsFixture.empty()));
        var tab = new OntologyChatTab(settings) {
            @Override public OWLModelManager getOWLModelManager() { return model; }
        };
        doAnswer(call -> {
            var closer = new Thread(tab::dispose, "native-disposal-during-chat-setup");
            closer.start(); closer.join(1000);
            assertFalse("Disposal must not wait for EDT", closer.isAlive());
            return null;
        }).when(model).addListener(any());
        SwingUtilities.invokeAndWait(tab::initialise);
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(labelsContain(tab, "Closed"));
            assertNull(find(tab, OntologyChatPanel.class));
            tab.dispose();
        });
        verify(model).addListener(any());
        verify(model).addOntologyChangeListener(any());
        verify(model).removeListener(any());
        verify(model).removeOntologyChangeListener(any());
        verify(settings).addListener(any());
        verify(settings).removeListener(any());
        verify(settings, never()).snapshot();
    }

    @Test public void closeDuringFailingDeferredSetupSuppressesStaleErrorPresentation() throws Exception {
        var model = mock(OWLModelManager.class);
        var settings = mock(ModelConnectionSettings.class, delegatesTo(ModelConnectionSettingsFixture.empty()));
        var tab = new OntologyChatTab(settings) {
            @Override public OWLModelManager getOWLModelManager() { return model; }
        };
        doAnswer(call -> {
            var closer = new Thread(tab::dispose, "close-before-deferred-error");
            closer.start(); closer.join(1000);
            assertFalse(closer.isAlive());
            throw new IllegalStateException("synthetic error after close");
        }).when(model).addListener(any());
        tab.initialise();
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(labelsContain(tab, "Closed"));
            assertFalse(labelsContain(tab, "synthetic error after close"));
            assertNull(find(tab, OntologyChatPanel.class));
        });
        verify(model).removeListener(any());
        verify(settings, never()).addListener(any());
    }

    @Test public void offEdtDisposalInvalidatesPendingCallbacksAndCleansOnEdt() throws Exception {
        var model = mock(OWLModelManager.class);
        var settings = mock(ModelConnectionSettings.class, delegatesTo(ModelConnectionSettingsFixture.empty()));
        var tab = new OntologyChatTab(settings) {
            @Override public OWLModelManager getOWLModelManager() { return model; }
        };
        SwingUtilities.invokeAndWait(tab::initialise);
        var callback = org.mockito.ArgumentCaptor.forClass(Runnable.class);
        verify(settings).addListener(callback.capture());
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            entered.countDown();
            try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
            catch (InterruptedException e) { throw new AssertionError(e); }
        });
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        try {
            callback.getValue().run(); // queued before disposal, must not rebuild after close
            tab.dispose(); tab.dispose();
            callback.getValue().run(); // already-in-flight settings callback after unsubscribe request
        } finally { release.countDown(); }
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(labelsContain(tab, "Closed"));
            assertNull(find(tab, OntologyChatPanel.class));
        });
        verify(settings).removeListener(callback.getValue());
        verify(model).removeListener(any());
        verify(model).removeOntologyChangeListener(any());
    }

    private static boolean labelsContain(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JLabel label && label.getText() != null && label.getText().contains(text)) return true;
            if (child instanceof Container container && labelsContain(container, text)) return true;
        }
        return false;
    }

    @Test public void dispatcherAddedTabCanBeSelectedAndClosedWithoutSettings() throws Exception {
        var model = mock(OWLModelManager.class);
        var settings = ModelConnectionSettingsFixture.empty();
        var workspace = new AtomicReference<Workspace>();
        var tab = new AtomicReference<OntologyChatTab>();
        SwingUtilities.invokeAndWait(() -> {
            workspace.set(new Workspace());
            tab.set(new OntologyChatTab(settings) {
                @Override public OWLModelManager getOWLModelManager() {
                    assertTrue("Model presentation setup belongs to EDT", SwingUtilities.isEventDispatchThread());
                    return model;
                }
            });
            var plugin = mock(WorkspaceTabPlugin.class);
            when(plugin.getId()).thenReturn("org.protege.ai.chat.OntologyChatTab");
            when(plugin.getLabel()).thenReturn("Ontology AI chat");
            when(plugin.getWorkspace()).thenReturn(workspace.get());
            tab.get().setup(plugin);
        });
        var failure = new AtomicReference<Throwable>();
        var dispatcher = new Thread(() -> {
            try { workspace.get().addTab(tab.get()); }
            catch (Throwable e) { failure.set(e); }
        }, "FelixDispatchQueue-lifecycle-test");
        dispatcher.start(); dispatcher.join(3000);
        assertFalse("Startup must not wait for EDT", dispatcher.isAlive());
        assertNull(failure.get());
        SwingUtilities.invokeAndWait(() -> {
            assertSame(tab.get(), workspace.get().getSelectedTab());
            assertNotNull(find(tab.get(), JLabel.class));
            assertNotNull(find(tab.get(), JButton.class));
            new WorkspaceTabCloseHandler().handleCloseTab(0, find(workspace.get(), JTabbedPane.class));
            assertEquals(0, workspace.get().getTabCount());
            assertTrue(workspace.get().getWorkspaceTabs().isEmpty());
        });
        verify(model).addListener(any());
        verify(model).removeListener(any());
        verify(model).addOntologyChangeListener(any());
        verify(model).removeOntologyChangeListener(any());
    }
}
