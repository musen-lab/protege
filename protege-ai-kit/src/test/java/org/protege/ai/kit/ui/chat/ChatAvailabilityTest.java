package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.ai.kit.chat.agent.ChatConversation;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.ui.preferences.ModelConnectionSettingsFixture;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.event.EventType;
import org.protege.editor.owl.model.event.OWLModelManagerChangeEvent;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLOntology;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ChatAvailabilityTest {
    private static <T extends Component> List<T> find(Container root, Class<T> type) {
        var result = new ArrayList<T>();
        for (var child : root.getComponents()) {
            if (type.isInstance(child)) result.add(type.cast(child));
            if (child instanceof Container container) result.addAll(find(container, type));
        }
        return result;
    }
    private static JButton button(Container root, String text) {
        return find(root, JButton.class).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
    }
    private static JTextArea input(Container root) {
        return find(root, JTextArea.class).stream().filter(JTextArea::isEditable).findFirst().orElseThrow();
    }
    private static void enter(Container root) {
        var input = input(root);
        var key = input.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        input.getActionMap().get(key).actionPerformed(new ActionEvent(input, ActionEvent.ACTION_PERFORMED, key.toString()));
    }
    private static void assertUnavailable(Container root) {
        assertFalse(button(root, "Send").isEnabled());
        var key = input(root).getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        assertFalse(input(root).getActionMap().get(key).isEnabled());
        assertFalse(button(root, "Reset chat").isEnabled());
        assertTrue(button(root, "Connection preferences...").isEnabled());
        assertTrue(find(root, JLabel.class).stream().anyMatch(l -> l.isVisible()
                && "Open an ontology to start chatting.".equals(l.getText())));
    }

    @Test public void noDocumentLoadEmptyDocumentRemoveAndReloadGuardBothSendPathsAndReset() throws Exception {
        var ontologies = OWLManager.createOWLOntologyManager();
        var active = new AtomicReference<OWLOntology>();
        var model = mock(OWLModelManager.class);
        when(model.getActiveOntology()).thenAnswer(call -> active.get());
        when(model.getOntologies()).thenAnswer(call -> ontologies.getOntologies());
        var editor = mock(OWLEditorKit.class);
        when(editor.get(AgentToolRegistry.ID)).thenReturn(new AgentToolRegistry(List.of()));
        var settings = ModelConnectionSettingsFixture.empty();
        var sessions = new AtomicInteger();
        var closes = new AtomicInteger();
        var guard = new AtomicReference<BooleanSupplier>();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var oldFinished = new CountDownLatch(1);
        var answered = new CountDownLatch(1);
        var tab = new OntologyChatTab(settings) {
            @Override public OWLModelManager getOWLModelManager() { return model; }
            @Override public OWLEditorKit getOWLEditorKit() { return editor; }
            @Override ChatConversation createConversation(ModelConnection connection, ToolRegistry registry, BooleanSupplier current) {
                int session = sessions.incrementAndGet(); guard.set(current);
                return new ChatConversation() {
                    public String reply(String message) {
                        if (session == 1) {
                            entered.countDown();
                            boolean done = false;
                            try {
                                while (!done) try { done = release.await(5, TimeUnit.SECONDS); }
                                catch (InterruptedException ignored) { /* Late completion must still be rejected. */ }
                                return "stale response";
                            } finally { oldFinished.countDown(); }
                        }
                        return "fresh answer";
                    }
                    public void close() { closes.incrementAndGet(); }
                };
            }
        };
        var listener = org.mockito.ArgumentCaptor.forClass(OWLModelManagerListener.class);
        try {
            SwingUtilities.invokeAndWait(() -> {
                tab.initialise();
                assertUnavailable(tab); // No-ontology state takes priority even before connection setup.
                input(tab).setText("not sent"); enter(tab); button(tab, "Send").doClick();
                assertEquals("not sent", input(tab).getText());
                assertEquals(0, sessions.get());
                settings.apply(new ModelConnectionOptions("http://localhost/v1", "fake", 30, null), new char[0]);
            });
            verify(model).addListener(listener.capture());
            var empty = ontologies.createOntology();
            assertEquals(0, empty.getSignature().size());
            active.set(empty);
            SwingUtilities.invokeAndWait(() -> {
                listener.getValue().handleChange(new OWLModelManagerChangeEvent(model, EventType.ACTIVE_ONTOLOGY_CHANGED));
                assertTrue(button(tab, "Send").isEnabled());
                assertFalse(button(tab, "Reset chat").isEnabled());
                input(tab).setText("accepted with zero entities"); enter(tab);
                assertTrue(button(tab, "Reset chat").isEnabled()); // Busy reset must remain usable to cancel.
                assertFalse(button(tab, "Send").isEnabled());
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertTrue(guard.get().getAsBoolean());
            // Low-level removal can leave a stale active reference; membership guards that before a UI event.
            ontologies.removeOntology(empty);
            assertFalse(guard.get().getAsBoolean());
            SwingUtilities.invokeAndWait(() -> {
                enter(tab); assertUnavailable(tab);
                listener.getValue().handleChange(new OWLModelManagerChangeEvent(model, EventType.ACTIVE_ONTOLOGY_CHANGED));
                assertUnavailable(tab);
                assertEquals(1, closes.get());
                assertEquals("", find(tab, JTextArea.class).getFirst().getText());
            });
            release.countDown(); assertTrue(oldFinished.await(5, TimeUnit.SECONDS));
            var next = ontologies.createOntology(); active.set(next);
            SwingUtilities.invokeAndWait(() -> {
                listener.getValue().handleChange(new OWLModelManagerChangeEvent(model, EventType.ONTOLOGY_LOADED));
                assertTrue(button(tab, "Send").isEnabled());
                assertFalse(button(tab, "Reset chat").isEnabled());
                assertFalse(find(tab, JTextArea.class).getFirst().getText().contains("stale response"));
                button(tab, "Send").addPropertyChangeListener("enabled", event -> {
                    if (Boolean.TRUE.equals(event.getNewValue())) answered.countDown();
                });
                input(tab).setText("next conversation"); button(tab, "Send").doClick();
            });
            assertTrue(answered.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(find(tab, JTextArea.class).getFirst().getText().contains("fresh answer"));
                assertTrue(button(tab, "Reset chat").isEnabled());
                button(tab, "Reset chat").doClick();
                assertFalse(button(tab, "Reset chat").isEnabled());
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("", find(tab, JTextArea.class).getFirst().getText());
                assertTrue(button(tab, "Send").isEnabled());
                assertFalse(button(tab, "Reset chat").isEnabled());
                assertEquals(2, sessions.get());
            });
        } finally { release.countDown(); SwingUtilities.invokeAndWait(tab::dispose); }
    }
}
