package org.protege.ai.chat.plugin;

import org.protege.ai.chat.agent.ChatConversation;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.chat.agent.ModelConnection;
import org.protege.ai.chat.agent.OpenAiConversation;
import org.protege.ai.chat.plugin.preferences.ChatPreferencesPanel;
import org.protege.ai.chat.plugin.preferences.ChatSettings;
import org.protege.ai.core.AgentToolServices;
import org.protege.editor.core.ui.preferences.PreferencesDialogPanel;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.event.EventType;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.protege.editor.owl.ui.OWLWorkspaceTab;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/** Actual Protégé workspace tab; owns UI/session resources, never the window registry or ontology model. */
public class OntologyChatTab extends OWLWorkspaceTab {
    private final ChatSettings settings;
    private final AtomicLong contextRevision = new AtomicLong();
    private final JLabel status = new JLabel();
    private final JPanel content = new JPanel(new BorderLayout());
    private final Runnable settingsChanged = () -> invalidate("Connection settings changed; conversation cleared.");
    private final OWLModelManagerListener modelChanged = event -> {
        if (event.getType() == EventType.ACTIVE_ONTOLOGY_CHANGED || event.getType() == EventType.ONTOLOGY_RELOADED
                || event.getType() == EventType.ONTOLOGY_LOADED) invalidate("Ontology changed; conversation cleared.");
    };
    private final OWLOntologyChangeListener axiomsChanged = changes -> invalidate("Ontology contents changed; conversation cleared.");
    private OWLModelManager modelManager;
    private OntologyChatPanel chat;
    private volatile boolean disposed;

    public OntologyChatTab() { this(ChatSettings.application()); }
    OntologyChatTab(ChatSettings settings) { this.settings = settings; }

    @Override public void initialise() {
        requireEdt();
        setLayout(new BorderLayout(6, 6));
        var controls = new JPanel(new FlowLayout(FlowLayout.LEADING));
        var preferences = new JButton("Connection preferences…");
        preferences.addActionListener(event -> PreferencesDialogPanel.showPreferencesDialog(ChatPreferencesPanel.LABEL, getOWLEditorKit()));
        controls.add(preferences); controls.add(status);
        add(controls, BorderLayout.NORTH); add(content, BorderLayout.CENTER);
        var notice = new JTextArea("Send transmits conversation and registered tool results to your configured endpoint. "
                + "Tools read the active ontology and imports. No telemetry or automatic ontology upload.");
        notice.setEditable(false); notice.setLineWrap(true); notice.setWrapStyleWord(true); notice.setOpaque(false);
        add(notice, BorderLayout.SOUTH);
        modelManager = getOWLModelManager();
        modelManager.addListener(modelChanged);
        modelManager.addOntologyChangeListener(axiomsChanged);
        settings.addListener(settingsChanged);
        rebuild("New conversation.");
    }

    private void invalidate(String reason) {
        contextRevision.incrementAndGet(); // Invalidates worker guards immediately, even before EDT receives the event.
        if (SwingUtilities.isEventDispatchThread()) rebuild(reason);
        else SwingUtilities.invokeLater(() -> rebuild(reason));
    }

    private void rebuild(String reason) {
        requireEdt();
        if (disposed) return;
        if (chat != null) chat.close();
        chat = null;
        content.removeAll();
        try {
            ModelConnection connection = settings.snapshot();
            var ontology = modelManager.getActiveOntology();
            if (ontology == null) {
                status.setText("Open an active ontology before chatting.");
            } else {
                var registry = AgentToolServices.getRegistry(getOWLEditorKit());
                long context = contextRevision.get();
                long configuration = settings.revision();
                chat = new OntologyChatPanel(guard -> createConversation(connection, registry,
                        () -> guard.getAsBoolean() && !disposed && contextRevision.get() == context
                                && settings.revision() == configuration && modelManager.getActiveOntology() == ontology));
                content.add(chat, BorderLayout.CENTER);
                status.setText(reason);
            }
        } catch (IllegalArgumentException e) {
            status.setText("Configure the API base URL and model in Connection preferences.");
        } catch (IllegalStateException e) {
            status.setText("The tool registry is unavailable. Reopen this tab after window initialization.");
        }
        content.revalidate(); content.repaint();
    }

    ChatConversation createConversation(ModelConnection connection, ToolRegistry registry, BooleanSupplier currentContext) {
        return new OpenAiConversation(connection, registry, currentContext);
    }

    @Override public void dispose() {
        requireEdt();
        if (disposed) return;
        disposed = true; contextRevision.incrementAndGet();
        settings.removeListener(settingsChanged);
        if (modelManager != null) {
            modelManager.removeListener(modelChanged);
            modelManager.removeOntologyChangeListener(axiomsChanged);
        }
        if (chat != null) chat.close();
        chat = null; content.removeAll(); status.setText("Closed");
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Chat tab must run on the event dispatch thread");
    }
}
