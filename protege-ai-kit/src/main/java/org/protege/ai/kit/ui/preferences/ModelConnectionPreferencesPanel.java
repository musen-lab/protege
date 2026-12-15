package org.protege.ai.kit.ui.preferences;

import com.google.common.html.HtmlEscapers;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.ModelConnectionSettings;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.connection.openai.OpenAiConnectionTester;
import org.protege.editor.core.ui.preferences.PreferencesPanel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** Native Preferences plugin. Edits remain a draft until the host calls applyChanges(). */
public final class ModelConnectionPreferencesPanel extends PreferencesPanel {
    public static final String LABEL = "AI model settings";
    private final ModelConnectionSettings settings;
    private final Consumer<String> errors;
    private final JTextField endpoint = new JTextField(40);
    private final JTextField model = new JTextField(28);
    private final JPasswordField key = new JPasswordField(28);
    private final JSpinner timeout = new JSpinner(new SpinnerNumberModel(30, 1, 120, 1));
    private final JCheckBox useTemperature = new JCheckBox("Override provider temperature");
    private final JSpinner temperature = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 2.0, 0.1));
    private final JButton testConnection = new JButton("Test connection");
    private final JLabel testStatus = new JLabel();
    private final Consumer<ModelConnection> connectionTester;
    private final ExecutorService testWorker = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "protege-connection-test");
        thread.setDaemon(true);
        return thread;
    });
    private Future<?> activeTest;
    private Timer testDeadline;
    private long testGeneration;
    private boolean dirty;
    private boolean disposed;

    public ModelConnectionPreferencesPanel() { this(ModelConnectionSettings.application(), null); }
    ModelConnectionPreferencesPanel(ModelConnectionSettings settings, Consumer<String> errors) {
        this(settings, errors, OpenAiConnectionTester::test);
    }
    ModelConnectionPreferencesPanel(ModelConnectionSettings settings, Consumer<String> errors, Consumer<ModelConnection> connectionTester) {
        this.settings = settings;
        this.errors = errors == null ? message -> JOptionPane.showMessageDialog(this, message, LABEL, JOptionPane.ERROR_MESSAGE) : errors;
        this.connectionTester = Objects.requireNonNull(connectionTester);
    }

    @Override public void initialise() {
        requireEdt();
        setLayout(new BorderLayout(8, 8));
        var fields = new JPanel(new GridBagLayout());
        fields.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        addField(fields, 0, "Model API endpoint", endpoint,
                "Full HTTP(S) URL for the model API. Accepts a base URL or a complete chat-completions URL. Example: https://api.openai.com/v1 or https://[CUSTOM_BASE].");
        addField(fields, 1, "Model", model,
                "Identifier of the model to use. Must be supported by your API endpoint. Example: gpt-6-luna.");
        addField(fields, 2, "API key", key,
                "Credential used to authenticate with the API. Optional for servers that do not require authentication.");
        addField(fields, 3, "Timeout", timeout,
                "Maximum time to wait for a model API request, in seconds.");
        var temperatureControls = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0)) {
            @Override public int getBaseline(int width, int height) {
                var size = useTemperature.getPreferredSize();
                int baseline = useTemperature.getBaseline(size.width, size.height);
                return baseline < 0 ? -1 : (height - size.height) / 2 + baseline;
            }
        };
        temperatureControls.setOpaque(false);
        temperatureControls.setFocusable(false);
        temperatureControls.add(useTemperature);
        temperatureControls.add(Box.createHorizontalStrut(8));
        temperatureControls.add(temperature);
        String temperatureHelp = "Controls response randomness. Lower values favor more predictable responses; higher values allow more variation. Supported values depend on the model.";
        addField(fields, 4, "Temperature", temperatureControls, temperatureHelp).setLabelFor(temperature);
        temperature.getAccessibleContext().setAccessibleDescription(temperatureHelp);
        useTemperature.getAccessibleContext().setAccessibleDescription("Select to override the provider default; leave unchecked to use the model default.");
        var actionLayout = new FlowLayout(FlowLayout.LEADING, 0, 0);
        actionLayout.setAlignOnBaseline(true);
        var actions = new JPanel(actionLayout) {
            @Override public int getBaseline(int width, int height) {
                var size = testConnection.getPreferredSize();
                return (height - size.height) / 2 + testConnection.getBaseline(size.width, size.height);
            }
        };
        actions.setOpaque(false); actions.setFocusable(false);
        testStatus.setFocusable(false); testStatus.setVisible(false);
        testStatus.getAccessibleContext().setAccessibleName("Connection test result");
        var checkLabel = new JLabel("Check API connection:");
        checkLabel.setHorizontalAlignment(SwingConstants.TRAILING);
        checkLabel.setFocusable(false); checkLabel.setLabelFor(testConnection);
        actions.add(checkLabel); actions.add(Box.createHorizontalStrut(8));
        actions.add(testConnection); actions.add(Box.createHorizontalStrut(8)); actions.add(testStatus);
        fields.add(actions, new GridBagConstraints(1, 10, 1, 1, 1, 0,
                GridBagConstraints.BASELINE_LEADING, GridBagConstraints.HORIZONTAL, new Insets(12, 0, 0, 0), 0, 0));
        testConnection.addActionListener(event -> testConnection());
        add(fields, BorderLayout.NORTH);
        var value = settings.values();
        endpoint.setText(value.endpoint()); model.setText(value.model()); timeout.setValue(value.timeoutSeconds());
        useTemperature.setSelected(value.temperature() != null);
        temperature.setValue(value.temperature() == null ? 0.0 : value.temperature());
        temperature.setEnabled(useTemperature.isSelected());
        char[] copy = settings.sessionKeyCopy();
        try { key.setText(new String(copy)); } finally { Arrays.fill(copy, '\0'); }
        DocumentListener changed = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { parametersChanged(); }
            public void removeUpdate(DocumentEvent e) { parametersChanged(); }
            public void changedUpdate(DocumentEvent e) { parametersChanged(); }
        };
        endpoint.getDocument().addDocumentListener(changed); model.getDocument().addDocumentListener(changed); key.getDocument().addDocumentListener(changed);
        ((JSpinner.DefaultEditor) timeout.getEditor()).getTextField().getDocument().addDocumentListener(changed);
        ((JSpinner.DefaultEditor) temperature.getEditor()).getTextField().getDocument().addDocumentListener(changed);
        timeout.addChangeListener(event -> parametersChanged()); temperature.addChangeListener(event -> parametersChanged());
        useTemperature.addActionListener(event -> { parametersChanged(); temperature.setEnabled(useTemperature.isSelected()); });
        dirty = false;
    }

    private static JLabel addField(JPanel panel, int row, String text, JComponent field, String example) {
        // Follow Creator property preferences: trailing bold label, baseline-aligned control, then right-column help.
        int gap = row == 0 ? 0 : 12;
        var label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        label.setHorizontalAlignment(SwingConstants.TRAILING);
        label.setFocusable(false);
        label.setLabelFor(field);
        panel.add(label, new GridBagConstraints(0, row * 2, 1, 1, 0, 0,
                GridBagConstraints.BASELINE_TRAILING, GridBagConstraints.NONE, new Insets(gap, 0, 0, 10), 0, 0));
        panel.add(field, new GridBagConstraints(1, row * 2, 1, 1, 1, 0,
                GridBagConstraints.BASELINE_LEADING, field instanceof JTextField ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE,
                new Insets(gap, 0, 0, 0), 0, 0));
        var help = new JLabel("<html><body style='width:350'>"
                + HtmlEscapers.htmlEscaper().escape(example) + "</body></html>");
        help.setFont(help.getFont().deriveFont(Font.PLAIN, 10f));
        help.setForeground(Color.GRAY);
        help.setFocusable(false);
        help.setBorder(BorderFactory.createEmptyBorder(3, 20, 7, 0));
        help.getAccessibleContext().setAccessibleName(example);
        field.getAccessibleContext().setAccessibleDescription(example);
        panel.add(help, new GridBagConstraints(1, row * 2 + 1, 1, 1, 1, 0,
                GridBagConstraints.LINE_START, GridBagConstraints.HORIZONTAL, new Insets(0, 0, 0, 0), 0, 0));
        return label;
    }

    private ModelConnectionOptions draftValues() throws java.text.ParseException {
        timeout.commitEdit();
        if (useTemperature.isSelected()) temperature.commitEdit();
        return new ModelConnectionOptions(endpoint.getText(), model.getText(), ((Number) timeout.getValue()).intValue(),
                useTemperature.isSelected() ? ((Number) temperature.getValue()).doubleValue() : null);
    }

    private void parametersChanged() {
        dirty = true;
        if (!disposed) cancelConnectionTest();
    }

    private void testConnection() {
        requireEdt();
        if (disposed || activeTest != null) return;
        ModelConnection connection;
        char[] secret = key.getPassword();
        try {
            var value = draftValues();
            connection = new ModelConnection(value.endpoint(), value.model(), value.timeoutSeconds(), value.temperature(), secret);
        } catch (java.text.ParseException | IllegalArgumentException e) {
            showTestResult("Invalid input.", false);
            return;
        } finally { Arrays.fill(secret, '\0'); }
        long token = ++testGeneration;
        testConnection.setEnabled(false);
        clearTestResult();
        testDeadline = new Timer(Math.toIntExact(connection.timeout().toMillis()), event -> {
            if (!disposed && token == testGeneration && activeTest != null) {
                cancelConnectionTest();
                showTestResult("Timed out.", false);
            }
        });
        testDeadline.setRepeats(false);
        activeTest = testWorker.submit(() -> {
            boolean succeeded;
            try {
                connectionTester.accept(connection);
                succeeded = true;
            } catch (Exception | LinkageError e) {
                // Never expose remote response/exception text, endpoint credentials or keys.
                succeeded = false;
            }
            boolean result = succeeded;
            SwingUtilities.invokeLater(() -> finishConnectionTest(token, result));
        });
        testDeadline.start();
    }

    private void finishConnectionTest(long token, boolean succeeded) {
        requireEdt();
        if (disposed || token != testGeneration || activeTest == null) return;
        if (testDeadline != null) testDeadline.stop();
        testDeadline = null; activeTest = null;
        testConnection.setEnabled(true);
        showTestResult(succeeded ? "Connected." : "Failed.", succeeded);
    }

    private void showTestResult(String message, boolean succeeded) {
        testStatus.setForeground(succeeded ? new Color(0, 110, 40) : new Color(170, 20, 20));
        testStatus.setText(message);
        testStatus.getAccessibleContext().setAccessibleDescription(message);
        testStatus.setVisible(true);
    }

    private void clearTestResult() {
        testStatus.setVisible(false); testStatus.setText("");
        testStatus.getAccessibleContext().setAccessibleDescription(null);
    }

    private void cancelConnectionTest() {
        requireEdt();
        testGeneration++;
        if (activeTest != null) activeTest.cancel(true);
        if (testDeadline != null) testDeadline.stop();
        activeTest = null; testDeadline = null;
        testConnection.setEnabled(!disposed);
        clearTestResult();
    }

    @Override public void applyChanges() {
        requireEdt();
        cancelConnectionTest();
        if (disposed || !dirty) return;
        char[] secret = key.getPassword();
        try {
            settings.apply(draftValues(), secret);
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
        if (disposed) return;
        disposed = true;
        cancelConnectionTest();
        testWorker.shutdownNow();
        char[] secret = key.getPassword(); Arrays.fill(secret, '\0'); key.setText("");
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Preferences must run on the event dispatch thread");
    }
}
