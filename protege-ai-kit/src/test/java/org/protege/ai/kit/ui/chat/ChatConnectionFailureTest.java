package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import org.protege.ai.kit.chat.LocalModelServer;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.ui.preferences.ModelConnectionSettingsFixture;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ChatConnectionFailureTest {
    private static <T extends Component> List<T> find(Container root, Class<T> type) {
        var result = new ArrayList<T>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) result.add(type.cast(child));
            if (child instanceof Container container) result.addAll(find(container, type));
        }
        return result;
    }

    @Test public void tabOpenApplyAndCloseNeverProbeAndNormalSendReportsActualSdkFailureWithoutPreflight() throws Exception {
        for (String mode : List.of("provider-error", "empty", "timeout")) {
            try (var server = new LocalModelServer()) {
                if (mode.equals("provider-error")) server.status = 500;
                if (mode.equals("empty")) server.text = "";
                if (mode.equals("timeout")) server.gate = new CountDownLatch(1);
                var settings = ModelConnectionSettingsFixture.empty();
                settings.apply(new ModelConnectionOptions(server.origin() + "/v1", "local-model", 1, null), new char[0]);
                var manager = mock(OWLModelManager.class);
                var ontology = OWLManager.createOWLOntologyManager().createOntology();
                var factory = ontology.getOWLOntologyManager().getOWLDataFactory();
                ontology.getOWLOntologyManager().addAxiom(ontology, factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:chat:test"))));
                when(manager.getActiveOntology()).thenReturn(ontology);
                when(manager.getOntologies()).thenReturn(java.util.Set.of(ontology));
                var editor = mock(OWLEditorKit.class);
                var registry = new AgentToolRegistry(List.of());
                when(editor.get(AgentToolRegistry.ID)).thenReturn(registry);
                var tab = new OntologyChatTab(settings) {
                    @Override public OWLModelManager getOWLModelManager() { return manager; }
                    @Override public OWLEditorKit getOWLEditorKit() { return editor; }
                };
                var failed = new CountDownLatch(1);
                var panel = new AtomicReference<OntologyChatPanel>();
                SwingUtilities.invokeAndWait(() -> {
                    tab.initialise();
                    assertTrue(server.requests.isEmpty());
                    settings.apply(new ModelConnectionOptions(server.origin() + "/v1", "local-model", 1, null), new char[0]);
                    assertTrue("Settings Apply/rebuild must not test the connection", server.requests.isEmpty());
                    panel.set(find(tab, OntologyChatPanel.class).getFirst());
                    var status = find(panel.get(), JLabel.class).getFirst();
                    assertTrue(status.getText().isEmpty());
                    assertFalse(status.isVisible());
                    status.addPropertyChangeListener("text", event -> {
                        assertTrue(SwingUtilities.isEventDispatchThread());
                        String text = String.valueOf(event.getNewValue());
                        if (text.contains("failed") || text.contains("timed out")) failed.countDown();
                    });
                    find(panel.get(), JTextArea.class).getLast().setText("normal chat prompt");
                    find(panel.get(), JButton.class).stream().filter(b -> "Send".equals(b.getText())).findFirst().orElseThrow().doClick();
                });
                try {
                    assertTrue(mode, failed.await(6, TimeUnit.SECONDS));
                    assertEquals("One actual Send request, not a preflight plus inference", 1, server.requests.size());
                    assertTrue(server.requests.getFirst().json().path("messages").toString().contains("normal chat prompt"));
                    assertFalse(server.requests.getFirst().json().path("messages").toString().contains("Reply only OK."));
                    SwingUtilities.invokeAndWait(() -> {
                        assertTrue(find(panel.get(), JButton.class).stream().filter(b -> "Send".equals(b.getText())).findFirst().orElseThrow().isEnabled());
                        assertTrue(find(panel.get(), JTextArea.class).getLast().isEnabled());
                        String transcript = find(panel.get(), JTextArea.class).getFirst().getText();
                        assertTrue(transcript.contains("Error:"));
                        assertFalse(transcript.contains("REMOTE-SENSITIVE-RESPONSE"));
                    });
                } finally { SwingUtilities.invokeAndWait(tab::dispose); }
                assertEquals("Closing the tab must not send a request", 1, server.requests.size());
            }
        }
    }
}
