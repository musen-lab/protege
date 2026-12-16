package org.protege.ai.kit.ui.chat;

import org.protege.ai.kit.chat.agent.ChatConversation;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.chat.agent.OntologyChatConversation;
import org.protege.ai.kit.ui.preferences.ModelConnectionPreferencesPanel;
import org.protege.ai.kit.settings.ModelConnectionSettings;
import org.protege.ai.core.AgentToolServices;
import org.protege.editor.core.ui.preferences.PreferencesDialogPanel;
import org.protege.editor.core.ui.util.ComponentFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.event.EventType;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.protege.editor.owl.ui.OWLWorkspaceTab;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public class OntologyChatTab extends OWLWorkspaceTab {

    private static final Logger logger = LoggerFactory.getLogger(OntologyChatTab.class);
    private final ModelConnectionSettings settings;
    private final AtomicLong contextRevision = new AtomicLong();
    private final AtomicBoolean initialisationRequested = new AtomicBoolean();
    private final AtomicBoolean disposed = new AtomicBoolean();

    private JLabel status;
    private JPanel content;
    private JButton preferences;
    private JPanel fallbackActions;
    private boolean ready;
    private boolean modelListenerAdded;
    private boolean axiomListenerAdded;
    private boolean settingsListenerAdded;
    private final Runnable settingsChanged = () -> invalidate("Connection settings changed; conversation cleared.");
    private final OWLModelManagerListener modelChanged = event -> {
        if (event.getType() == EventType.ACTIVE_ONTOLOGY_CHANGED
                || event.getType() == EventType.ONTOLOGY_RELOADED
                || event.getType() == EventType.ONTOLOGY_LOADED)
            invalidate("");
    };
    private final OWLOntologyChangeListener axiomsChanged = changes ->
            invalidate("");
    private OWLModelManager modelManager;
    private OntologyChatPanel chat;

    public OntologyChatTab() { this(ModelConnectionSettings.application()); }
    OntologyChatTab(ModelConnectionSettings settings) { this.settings = settings; }

    @Override
    public void initialise() {
        if (disposed.get() || !initialisationRequested.compareAndSet(false, true)) return;
        if (SwingUtilities.isEventDispatchThread()) {
            initialiseOnEdt();
        } else {
            SwingUtilities.invokeLater(() -> {
                if (disposed.get()) return;
                try {
                    initialiseOnEdt();
                } catch (Exception e) {
                    logger.error("An error occurred whilst initialising chat tab '{}' ({}).", getLabel(), getId(), e);
                    if (disposed.get()) return; // A close during setup wins over deferred error presentation.
                    removeAll();
                    setLayout(new BorderLayout());
                    add(ComponentFactory.createExceptionComponent(e.getMessage(), e, null), BorderLayout.CENTER);
                    revalidate(); repaint();
                }
            });
        }
    }

    private void initialiseOnEdt() {
        requireEdt();
        if (disposed.get()) return;
        try {
            assembleOnEdt();
        } catch (RuntimeException e) {
            contextRevision.incrementAndGet();
            try {
                disposeOnEdt();
            }
            catch (RuntimeException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    private void assembleOnEdt() {
        status = new JLabel("Loading chat…");
        content = new JPanel(new BorderLayout());
        setLayout(new BorderLayout(6, 6));
        preferences = new JButton("Connection preferences...");
        preferences.addActionListener(event ->
                PreferencesDialogPanel.showPreferencesDialog(ModelConnectionPreferencesPanel.LABEL, getOWLEditorKit()));
        fallbackActions = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        add(status, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);
        modelManager = getOWLModelManager();
        modelListenerAdded = true;
        modelManager.addListener(modelChanged);
        axiomListenerAdded = true;
        modelManager.addOntologyChangeListener(axiomsChanged);
        settingsListenerAdded = true;
        settings.addListener(settingsChanged);
        ready = true;
        if (disposed.get()) disposeOnEdt();
        else rebuild("New conversation.");
    }

    private void invalidate(String reason) {
        contextRevision.incrementAndGet(); // Invalidates worker guards immediately, even before EDT receives the event.
        if (SwingUtilities.isEventDispatchThread()) rebuild(reason);
        else SwingUtilities.invokeLater(() -> rebuild(reason));
    }

    private void rebuild(String reason) {
        requireEdt();
        if (disposed.get() || !ready) return;
        if (chat != null) chat.close();
        chat = null;
        content.removeAll();
        fallbackActions.add(preferences);
        add(fallbackActions, BorderLayout.SOUTH);
        try {
            var ontology = activeOntology();
            if (ontology == null) {
                chat = new OntologyChatPanel(guard -> {
                    throw new IllegalStateException("No active ontology");
                }, preferences, () -> false);
                remove(fallbackActions);
                content.add(chat, BorderLayout.CENTER);
                status.setText("");
            } else {
                ModelConnection connection = settings.snapshot();
                var registry = AgentToolServices.getRegistry(getOWLEditorKit());
                long context = contextRevision.get();
                long configuration = settings.revision();
                chat = new OntologyChatPanel(guard -> createConversation(connection, registry,
                        () -> guard.getAsBoolean()
                                && !disposed.get()
                                && contextRevision.get() == context
                                && settings.revision() == configuration
                                && activeOntology() == ontology), preferences, () -> activeOntology() != null);
                remove(fallbackActions);
                content.add(chat, BorderLayout.CENTER);
                status.setText(reason);
            }
        } catch (IllegalArgumentException e) {
            status.setText("Configure the API URL and model in Connection preferences.");
        } catch (IllegalStateException e) {
            status.setText("The tool registry is unavailable. Reopen this tab after window initialization.");
        }
        status.setVisible(!status.getText().isBlank());
        revalidate(); repaint();
    }

    private OWLOntology activeOntology() {
        var ontology = modelManager.getActiveOntology();
        // A removed/stale root is not an open document; an empty but managed ontology is.
        return ontology != null && modelManager.getOntologies().contains(ontology) ? ontology : null;
    }

    ChatConversation createConversation(ModelConnection connection, ToolRegistry registry, BooleanSupplier currentContext) {
        return OntologyChatConversation.create(connection, registry, currentContext);
    }

    @Override public void dispose() {
        if (!disposed.compareAndSet(false, true)) return;
        contextRevision.incrementAndGet(); // Cancel guards before any deferred EDT cleanup.
        if (SwingUtilities.isEventDispatchThread()) disposeOnEdt();
        else SwingUtilities.invokeLater(() -> {
            try { disposeOnEdt(); }
            catch (Exception e) {
                logger.error("An error occurred whilst disposing chat tab '{}' ({}).", getLabel(), getId(), e);
            }
        });
    }

    private void disposeOnEdt() {
        requireEdt();
        ready = false;
        try {
            if (settingsListenerAdded) {
                settingsListenerAdded = false;
                settings.removeListener(settingsChanged);
            }
        } finally {
            try {
                if (modelListenerAdded) {
                    modelListenerAdded = false;
                    modelManager.removeListener(modelChanged);
                }
            } finally {
                try {
                    if (axiomListenerAdded) {
                        axiomListenerAdded = false;
                        modelManager.removeOntologyChangeListener(axiomsChanged);
                    }
                } finally {
                    try { if (chat != null) chat.close(); }
                    finally {
                        chat = null;
                        if (content != null) content.removeAll();
                        if (status != null) status.setText("Closed");
                    }
                }
            }
        }
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Chat tab must run on the event dispatch thread");
        }
    }
}
