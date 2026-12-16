package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.ai.kit.chat.agent.ChatConversation;
import org.protege.ai.kit.chat.agent.OntologyChatSession;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.ui.preferences.ModelConnectionSettingsFixture;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.event.EventType;
import org.protege.editor.owl.model.event.OWLModelManagerChangeEvent;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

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

    @Test public void contentRemovedAfterSendAcceptanceIsRejectedByRealSessionBeforeModelCall() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var root = manager.createOntology();
        var factory = manager.getOWLDataFactory();
        var declaration = factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:chat:queued")));
        manager.addAxiom(root, declaration);
        var model = mock(OWLModelManager.class);
        when(model.getActiveOntology()).thenReturn(root);
        when(model.getOntologies()).thenAnswer(call -> manager.getOntologies());
        var editor = mock(OWLEditorKit.class);
        when(editor.get(AgentToolRegistry.ID)).thenReturn(new AgentToolRegistry(List.of()));
        var settings = ModelConnectionSettingsFixture.empty();
        settings.apply(new ModelConnectionOptions("http://localhost/v1", "fake", 30, null), new char[0]);
        var factories = new AtomicInteger();
        var modelCalls = new AtomicInteger();
        var checked = new CountDownLatch(1);
        var unavailable = new CountDownLatch(1);
        var tab = new OntologyChatTab(settings) {
            public OWLModelManager getOWLModelManager() { return model; }
            public OWLEditorKit getOWLEditorKit() { return editor; }
            ChatConversation createConversation(ModelConnection c, ToolRegistry r, BooleanSupplier guard) {
                factories.incrementAndGet();
                manager.removeAxiom(root, declaration); // Accepted UI send, but no content when the worker starts.
                var session = new OntologyChatSession(new ChatModel() {
                    public ChatResponse doChat(ChatRequest request) {
                        modelCalls.incrementAndGet(); throw new AssertionError("No request from an empty context");
                    }
                }, java.util.Map.of(), guard);
                return new ChatConversation() {
                    public String reply(String message) { try { return session.reply(message); } finally { checked.countDown(); } }
                    public void close() { session.close(); }
                };
            }
        };
        var content = org.mockito.ArgumentCaptor.forClass(OWLOntologyChangeListener.class);
        try {
            SwingUtilities.invokeAndWait(() -> {
                tab.initialise();
                find(tab, JLabel.class).forEach(label -> label.addPropertyChangeListener("text", event -> {
                    if ("Open an ontology to start chatting.".equals(event.getNewValue())) unavailable.countDown();
                }));
                input(tab).setText("accepted before content disappears"); enter(tab);
            });
            assertTrue(checked.await(5, TimeUnit.SECONDS));
            assertTrue(unavailable.await(5, TimeUnit.SECONDS));
            verify(model).addOntologyChangeListener(content.capture());
            SwingUtilities.invokeAndWait(() -> {
                assertUnavailable(tab);
                assertEquals(1, factories.get());
                assertEquals(0, modelCalls.get());
                input(tab).setText("must not retry empty"); enter(tab); button(tab, "Send").doClick();
                assertEquals("must not retry empty", input(tab).getText());
                content.getValue().ontologiesChanged(List.of(new RemoveAxiom(root, declaration)));
                assertUnavailable(tab);
                assertEquals("", find(tab, JTextArea.class).getFirst().getText());
                assertEquals(0, modelCalls.get());
            });
        } finally { SwingUtilities.invokeAndWait(tab::dispose); }
    }

    @Test public void emptyContentInOneWindowDoesNotDisableAnotherWindow() throws Exception {
        var managerA = OWLManager.createOWLOntologyManager();
        var managerB = OWLManager.createOWLOntologyManager();
        var rootA = managerA.createOntology();
        var rootB = managerB.createOntology();
        var factory = managerB.getOWLDataFactory();
        var declaration = factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:chat:window")));
        managerB.addAxiom(rootB, declaration);
        var modelA = mock(OWLModelManager.class);
        var modelB = mock(OWLModelManager.class);
        when(modelA.getActiveOntology()).thenReturn(rootA);
        when(modelB.getActiveOntology()).thenReturn(rootB);
        when(modelA.getOntologies()).thenAnswer(call -> managerA.getOntologies());
        when(modelB.getOntologies()).thenAnswer(call -> managerB.getOntologies());
        var editorA = mock(OWLEditorKit.class);
        var editorB = mock(OWLEditorKit.class);
        when(editorA.get(AgentToolRegistry.ID)).thenReturn(new AgentToolRegistry(List.of()));
        when(editorB.get(AgentToolRegistry.ID)).thenReturn(new AgentToolRegistry(List.of()));
        var settings = ModelConnectionSettingsFixture.empty();
        settings.apply(new ModelConnectionOptions("http://localhost/v1", "fake", 30, null), new char[0]);
        var requests = new AtomicInteger();
        var tabA = new OntologyChatTab(settings) {
            public OWLModelManager getOWLModelManager() { return modelA; }
            public OWLEditorKit getOWLEditorKit() { return editorA; }
            ChatConversation createConversation(ModelConnection c, ToolRegistry r, BooleanSupplier guard) {
                requests.incrementAndGet(); throw new AssertionError("No disabled/eager request");
            }
        };
        var tabB = new OntologyChatTab(settings) {
            public OWLModelManager getOWLModelManager() { return modelB; }
            public OWLEditorKit getOWLEditorKit() { return editorB; }
            ChatConversation createConversation(ModelConnection c, ToolRegistry r, BooleanSupplier guard) {
                requests.incrementAndGet(); throw new AssertionError("No disabled/eager request");
            }
        };
        var content = org.mockito.ArgumentCaptor.forClass(OWLOntologyChangeListener.class);
        try {
            SwingUtilities.invokeAndWait(() -> { tabA.initialise(); tabB.initialise(); });
            verify(modelA).addOntologyChangeListener(content.capture());
            SwingUtilities.invokeAndWait(() -> {
                assertUnavailable(tabA);
                assertTrue(button(tabB, "Send").isEnabled());
                var originalB = find(tabB, OntologyChatPanel.class).getFirst();
                input(tabA).setText("must not send"); enter(tabA); button(tabA, "Send").doClick();
                assertEquals("must not send", input(tabA).getText());
                managerA.addAxiom(rootA, declaration);
                content.getValue().ontologiesChanged(List.of(new AddAxiom(rootA, declaration)));
                assertTrue(button(tabA, "Send").isEnabled());
                managerA.removeAxiom(rootA, declaration);
                content.getValue().ontologiesChanged(List.of(new RemoveAxiom(rootA, declaration)));
                assertUnavailable(tabA);
                assertSame(originalB, find(tabB, OntologyChatPanel.class).getFirst());
                assertTrue(button(tabB, "Send").isEnabled());
                assertEquals(0, requests.get());
            });
        } finally { SwingUtilities.invokeAndWait(() -> { tabA.dispose(); tabB.dispose(); }); }
    }

    @Test public void noDocumentAndEmptyContentTransitionsGuardBothSendPathsAndReset() throws Exception {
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
        var content = org.mockito.ArgumentCaptor.forClass(OWLOntologyChangeListener.class);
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
            verify(model).addOntologyChangeListener(content.capture());
            var empty = ontologies.createOntology();
            assertTrue(empty.isEmpty());
            active.set(empty);
            SwingUtilities.invokeAndWait(() -> {
                listener.getValue().handleChange(new OWLModelManagerChangeEvent(model, EventType.ACTIVE_ONTOLOGY_CHANGED));
                assertUnavailable(tab);
                input(tab).setText("empty ontology must not send"); enter(tab); button(tab, "Send").doClick();
                assertEquals(0, sessions.get());
            });
            var factory = ontologies.getOWLDataFactory();
            var declaration = factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:chat:content")));
            ontologies.addAxiom(empty, declaration);
            SwingUtilities.invokeAndWait(() -> {
                content.getValue().ontologiesChanged(List.of(new AddAxiom(empty, declaration)));
                assertTrue(button(tab, "Send").isEnabled());
                assertFalse(button(tab, "Reset chat").isEnabled());
                input(tab).setText("accepted with content"); enter(tab);
                assertTrue(button(tab, "Reset chat").isEnabled()); // Busy reset must remain usable to cancel.
                assertFalse(button(tab, "Send").isEnabled());
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertTrue(guard.get().getAsBoolean());
            // Removing the last content item disables the same managed root even before its queued UI event.
            ontologies.removeAxiom(empty, declaration);
            assertTrue(ontologies.getOntologies().contains(empty));
            assertFalse(guard.get().getAsBoolean());
            SwingUtilities.invokeAndWait(() -> {
                enter(tab); assertUnavailable(tab);
                content.getValue().ontologiesChanged(List.of(new RemoveAxiom(empty, declaration)));
                assertUnavailable(tab);
                assertEquals(1, closes.get());
                assertEquals("", find(tab, JTextArea.class).getFirst().getText());
            });
            release.countDown(); assertTrue(oldFinished.await(5, TimeUnit.SECONDS));
            var next = ontologies.createOntology(); active.set(next);
            SwingUtilities.invokeAndWait(() -> {
                listener.getValue().handleChange(new OWLModelManagerChangeEvent(model, EventType.ONTOLOGY_LOADED));
                assertUnavailable(tab); // A loaded empty document follows the same native rule.
            });
            var annotation = factory.getOWLAnnotation(factory.getRDFSComment(), factory.getOWLLiteral("Content without axioms"));
            ontologies.applyChange(new AddOntologyAnnotation(next, annotation));
            assertEquals(0, next.getAxiomCount());
            assertFalse(next.isEmpty());
            SwingUtilities.invokeAndWait(() -> {
                content.getValue().ontologiesChanged(List.of(new AddOntologyAnnotation(next, annotation)));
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
