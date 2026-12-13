package org.protege.ai.chat.plugin.preferences;

import org.protege.editor.core.ui.preferences.PreferencesPanel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.Arrays;
import java.util.function.Consumer;

/** Native Preferences plugin. Edits remain a draft until the host calls applyChanges(). */
public final class ChatPreferencesPanel extends PreferencesPanel {
    public static final String LABEL = "Ontology AI chat";
    private final ChatSettings settings;
    private final Consumer<String> errors;
    private final JTextField endpoint = new JTextField(40);
    private final JTextField model = new JTextField(28);
    private final JPasswordField key = new JPasswordField(28);
    private final JSpinner timeout = new JSpinner(new SpinnerNumberModel(30, 1, 120, 1));
    private final JCheckBox useTemperature = new JCheckBox("Override provider temperature");
    private final JSpinner temperature = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 2.0, 0.1));
    private boolean dirty;
    private boolean disposed;

    public ChatPreferencesPanel() { this(ChatSettings.application(), null); }
    ChatPreferencesPanel(ChatSettings settings, Consumer<String> errors) {
        this.settings = settings;
        this.errors = errors == null ? message -> JOptionPane.showMessageDialog(this, message, LABEL, JOptionPane.ERROR_MESSAGE) : errors;
    }

    @Override public void initialise() {
        requireEdt();
        setLayout(new BorderLayout(8, 8));
        var fields = new JPanel(new GridLayout(0, 2, 8, 8));
        addField(fields, "API URL (base or full chat/completions)", endpoint);
        addField(fields, "Model identifier", model);
        addField(fields, "API key (session only; blank clears)", key);
        addField(fields, "Request timeout (seconds)", timeout);
        fields.add(useTemperature); fields.add(temperature);
        add(fields, BorderLayout.NORTH);
        var notice = new JTextArea("Enter an API base URL (include /v1 if required) or the full /chat/completions URL. "
                + "Custom proxy prefixes are retained; full URLs are saved as the equivalent base URL.\n\n"
                + "Non-secret settings persist. The masked optional key is kept only until Protégé exits. "
                + "Apply changes or clears that session key; Cancel leaves it unchanged.\n\n"
                + "Send transmits conversation messages and registry tool results (ontology identifiers/labels) to the configured endpoint. "
                + "Opening or applying Preferences makes no network request.");
        notice.setEditable(false); notice.setLineWrap(true); notice.setWrapStyleWord(true); notice.setOpaque(false);
        add(notice, BorderLayout.CENTER);
        var value = settings.values();
        endpoint.setText(value.endpoint()); model.setText(value.model()); timeout.setValue(value.timeoutSeconds());
        useTemperature.setSelected(value.temperature() != null);
        temperature.setValue(value.temperature() == null ? 0.0 : value.temperature());
        temperature.setEnabled(useTemperature.isSelected());
        char[] copy = settings.sessionKeyCopy();
        try { key.setText(new String(copy)); } finally { Arrays.fill(copy, '\0'); }
        DocumentListener changed = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { dirty = true; }
            public void removeUpdate(DocumentEvent e) { dirty = true; }
            public void changedUpdate(DocumentEvent e) { dirty = true; }
        };
        endpoint.getDocument().addDocumentListener(changed); model.getDocument().addDocumentListener(changed); key.getDocument().addDocumentListener(changed);
        timeout.addChangeListener(event -> dirty = true); temperature.addChangeListener(event -> dirty = true);
        useTemperature.addActionListener(event -> { dirty = true; temperature.setEnabled(useTemperature.isSelected()); });
        dirty = false;
    }

    private static void addField(JPanel panel, String text, JComponent field) {
        var label = new JLabel(text); label.setLabelFor(field); panel.add(label); panel.add(field);
    }

    @Override public void applyChanges() {
        requireEdt();
        if (disposed || !dirty) return;
        char[] secret = key.getPassword();
        try {
            timeout.commitEdit();
            if (useTemperature.isSelected()) temperature.commitEdit();
            settings.apply(new ChatSettings.Values(endpoint.getText(), model.getText(),
                    ((Number) timeout.getValue()).intValue(), useTemperature.isSelected() ? ((Number) temperature.getValue()).doubleValue() : null), secret);
            endpoint.setText(settings.values().endpoint());
            dirty = false;
        } catch (java.text.ParseException e) {
            errors.accept("Enter valid numeric connection options within the displayed ranges.");
        } catch (IllegalArgumentException e) {
            errors.accept("Enter a valid HTTP(S) API URL (base or full chat/completions), model, timeout (1–120 seconds), optional temperature (0–2), and single-line key.");
        } catch (RuntimeException e) {
            errors.accept("Connection settings could not be saved.");
        } finally { Arrays.fill(secret, '\0'); }
    }

    @Override public void dispose() {
        requireEdt();
        disposed = true;
        char[] secret = key.getPassword(); Arrays.fill(secret, '\0'); key.setText("");
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Preferences must run on the event dispatch thread");
    }
}
