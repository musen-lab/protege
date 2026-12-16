package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.kit.chat.agent.ChatConversation;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.ui.preferences.ModelConnectionPreferencesPanel;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.ui.preferences.ModelConnectionSettingsFixture;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.editor.core.ui.preferences.PreferencesPanel;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.event.EventType;
import org.protege.editor.owl.model.event.OWLModelManagerChangeEvent;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.protege.editor.owl.ui.OWLWorkspaceTab;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import javax.swing.*;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class OntologyChatTabTest {
    private static <T extends Component> List<T> components(Container root, Class<T> type) {
        var found = new ArrayList<T>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) found.add(type.cast(child));
            if (child instanceof Container container) found.addAll(components(container, type));
        }
        return found;
    }

    @Test public void realTabAssemblyClearsOnOntologyAndConfigurationChangesAndDetachesListeners() throws Exception {
        var modelManager = mock(OWLModelManager.class);
        var ontology = OWLManager.createOWLOntologyManager().createOntology();
        var factory = ontology.getOWLOntologyManager().getOWLDataFactory();
        ontology.getOWLOntologyManager().addAxiom(ontology, factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:chat:test"))));
        var active = new AtomicReference<>(ontology);
        when(modelManager.getActiveOntology()).thenAnswer(call -> active.get());
        when(modelManager.getOntologies()).thenAnswer(call -> java.util.Set.of(active.get()));
        var editor = mock(OWLEditorKit.class);
        var registry = new AgentToolRegistry(List.of());
        when(editor.get(AgentToolRegistry.ID)).thenReturn(registry);
        var settings = ModelConnectionSettingsFixture.empty();
        settings.apply(new ModelConnectionOptions("http://localhost/v1", "first", 30, null), new char[0]);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var exited = new CountDownLatch(1);
        var closed = new AtomicInteger();
        var guard = new AtomicReference<BooleanSupplier>();
        class Tab extends OntologyChatTab {
            Tab() { super(settings); }
            @Override public OWLModelManager getOWLModelManager() { return modelManager; }
            @Override public OWLEditorKit getOWLEditorKit() { return editor; }
            @Override ChatConversation createConversation(ModelConnection connection, ToolRegistry supplied, BooleanSupplier current) {
                assertFalse(SwingUtilities.isEventDispatchThread());
                assertSame(registry, supplied);
                assertEquals("first", connection.model());
                guard.set(current);
                return new ChatConversation() {
                    public String reply(String message) {
                        entered.countDown();
                        try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                        finally { exited.countDown(); }
                        return "stale response";
                    }
                    public void close() { closed.incrementAndGet(); }
                };
            }
        }
        var tab = new Tab();
        try {
            SwingUtilities.invokeAndWait(tab::initialise);
            var modelEvents = ArgumentCaptor.forClass(OWLModelManagerListener.class);
            var axiomEvents = ArgumentCaptor.forClass(OWLOntologyChangeListener.class);
            verify(modelManager).addListener(modelEvents.capture());
            verify(modelManager).addOntologyChangeListener(axiomEvents.capture());
            var originalPanel = new AtomicReference<OntologyChatPanel>();
            SwingUtilities.invokeAndWait(() -> {
                var panel = components(tab, OntologyChatPanel.class).getFirst(); originalPanel.set(panel);
                assertEquals(List.of("Connection preferences...", "Reset chat", "Send"),
                        components(tab, JButton.class).stream().map(JButton::getText).filter(text -> !text.isEmpty()).toList());
                assertTrue(components(tab, JTextArea.class).stream().noneMatch(t -> t.getText().contains("Send transmits")));
                assertTrue(components(tab, JLabel.class).stream().noneMatch(l -> "Ready".equals(l.getText())));
                components(panel, JTextArea.class).getLast().setText("hello");
                components(panel, JButton.class).stream().filter(b -> b.getText().equals("Send")).findFirst().orElseThrow().doClick();
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertTrue(guard.get().getAsBoolean());
            // Listener may arrive outside EDT; guard must invalidate immediately, UI reset follows on EDT.
            active.set(OWLManager.createOWLOntologyManager().createOntology());
            modelEvents.getValue().handleChange(new OWLModelManagerChangeEvent(modelManager, EventType.ACTIVE_ONTOLOGY_CHANGED));
            assertFalse(guard.get().getAsBoolean());
            SwingUtilities.invokeAndWait(() -> {
                assertNotSame(originalPanel.get(), components(tab, OntologyChatPanel.class).getFirst());
                assertEquals(1, closed.get());
                assertTrue(components(tab, JLabel.class).stream().noneMatch(l -> l.isVisible()
                        && l.getText().toLowerCase().contains("ontology changed")));
                assertEquals("", components(components(tab, OntologyChatPanel.class).getFirst(), JTextArea.class).getFirst().getText());
            });
            assertTrue(exited.await(5, TimeUnit.SECONDS));
            release.countDown();
            var ontologyPanel = new AtomicReference<OntologyChatPanel>();
            SwingUtilities.invokeAndWait(() -> ontologyPanel.set(components(tab, OntologyChatPanel.class).getFirst()));
            axiomEvents.getValue().ontologiesChanged(List.of());
            SwingUtilities.invokeAndWait(() -> {
                assertNotSame(ontologyPanel.get(), components(tab, OntologyChatPanel.class).getFirst());
                assertTrue(components(tab, JLabel.class).stream().noneMatch(l -> l.isVisible()
                        && l.getText().toLowerCase().contains("ontology contents changed")));
            });
            var previous = new AtomicReference<OntologyChatPanel>();
            SwingUtilities.invokeAndWait(() -> previous.set(components(tab, OntologyChatPanel.class).getFirst()));
            settings.apply(new ModelConnectionOptions("http://localhost/v1", "second", 30, null), new char[0]);
            SwingUtilities.invokeAndWait(() -> {
                assertNotSame(previous.get(), components(tab, OntologyChatPanel.class).getFirst());
                assertFalse(components(tab, JTextArea.class).stream().anyMatch(t -> t.getText().contains("stale response")));
                tab.dispose(); tab.dispose();
            });
            verify(modelManager).removeListener(modelEvents.getValue());
            verify(modelManager).removeOntologyChangeListener(axiomEvents.getValue());
            settings.apply(new ModelConnectionOptions("http://localhost/v1", "third", 30, null), new char[0]);
            SwingUtilities.invokeAndWait(() -> assertTrue(components(tab, OntologyChatPanel.class).isEmpty()));
            assertTrue(registry.listTools().isEmpty()); // Tab does not dispose shared registry.
        } finally { release.countDown(); SwingUtilities.invokeAndWait(tab::dispose); }
    }

    @Test public void invalidSettingsShowConfigurationStateWithoutCreatingModel() throws Exception {
        var settings = ModelConnectionSettingsFixture.empty();
        var modelManager = mock(OWLModelManager.class);
        var ontology = OWLManager.createOWLOntologyManager().createOntology();
        var factory = ontology.getOWLOntologyManager().getOWLDataFactory();
        ontology.getOWLOntologyManager().addAxiom(ontology, factory.getOWLDeclarationAxiom(factory.getOWLClass(IRI.create("urn:chat:test"))));
        when(modelManager.getActiveOntology()).thenReturn(ontology);
        when(modelManager.getOntologies()).thenReturn(java.util.Set.of(ontology));
        var tab = new OntologyChatTab(settings) {
            @Override public OWLModelManager getOWLModelManager() { return modelManager; }
            @Override ChatConversation createConversation(ModelConnection c, ToolRegistry r, BooleanSupplier g) {
                throw new AssertionError("No model can be created before valid config and Send");
            }
        };
        SwingUtilities.invokeAndWait(() -> {
            tab.initialise();
            assertTrue(components(tab, OntologyChatPanel.class).isEmpty());
            assertTrue(components(tab, JLabel.class).stream().anyMatch(l -> l.isVisible() && l.getText().contains("Configure")));
            var preferences = components(tab, JButton.class).getFirst();
            assertEquals("Connection preferences...", preferences.getText());
            assertEquals(BorderLayout.SOUTH, ((BorderLayout) tab.getLayout()).getConstraints(preferences.getParent()));
            assertTrue(components(tab, JTextArea.class).isEmpty());
            tab.dispose();
        });
    }

    @Test public void pluginDescriptorRegistersLoadableNativeTabAndPreferencesClasses() throws Exception {
        try (var resource = getClass().getResourceAsStream("/plugin.xml")) {
            assertNotNull(resource);
            var factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            var document = factory.newDocumentBuilder().parse(resource);
            var extensions = document.getElementsByTagName("extension");
            assertEquals(6, extensions.getLength());
            for (int i = 0; i < extensions.getLength(); i++) {
                var element = (org.w3c.dom.Element) extensions.item(i);
                var implementation = Class.forName(((org.w3c.dom.Element) element.getElementsByTagName("class").item(0)).getAttribute("value"));
                assertNotNull(implementation.getConstructor());
                if (element.getAttribute("point").equals("org.protege.ai.core.AgentTool")) {
                    assertTrue(org.protege.ai.api.AgentToolFactory.class.isAssignableFrom(implementation));
                    continue;
                }
                String label = ((org.w3c.dom.Element) element.getElementsByTagName("label").item(0)).getAttribute("value");
                if (element.getAttribute("point").endsWith("WorkspaceTab")) {
                    assertEquals("Ontology AI chat", label);
                    assertTrue(OWLWorkspaceTab.class.isAssignableFrom(implementation));
                    assertEquals("OWLEditorKit", ((org.w3c.dom.Element) element.getElementsByTagName("editorKitId").item(0)).getAttribute("value"));
                } else {
                    assertEquals("org.protege.editor.core.application.preferencespanel", element.getAttribute("point"));
                    assertEquals(implementation == org.protege.ai.kit.ui.preferences.AgentToolsPreferencesPanel.class
                            ? org.protege.ai.kit.ui.preferences.AgentToolsPreferencesPanel.LABEL
                            : ModelConnectionPreferencesPanel.LABEL, label);
                    assertTrue(PreferencesPanel.class.isAssignableFrom(implementation));
                }
            }
        }
    }
}
