package org.protege.ai.kit.ui.preferences;

import com.sun.net.httpserver.HttpServer;
import org.junit.Test;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.kit.settings.ModelConnectionSettings;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.settings.internal.PreferencesModelConnectionSettings;
import org.protege.ai.kit.chat.agent.OntologyChatConversation;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.editor.core.prefs.Preferences;
import org.protege.editor.core.ui.preferences.PreferencesLayoutPanel;

import javax.swing.*;
import java.awt.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ModelConnectionPreferencesPanelTest {
    private static final String TEST_KEY = "synthetic-session-only";

    private static class Store {
        final Map<String, Object> persisted = new HashMap<>();
        final Preferences preferences = mock(Preferences.class, call -> {
            String name = call.getMethod().getName();
            if (name.startsWith("put")) { persisted.put(call.getArgument(0), call.getArgument(1)); return null; }
            if (name.startsWith("get")) return persisted.getOrDefault(call.getArgument(0), call.getArgument(1));
            return null;
        });
        final ModelConnectionSettings settings = new PreferencesModelConnectionSettings(preferences);
    }

    private static <T extends Component> List<T> components(Container root, Class<T> type) {
        var found = new ArrayList<T>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) found.add(type.cast(child));
            if (child instanceof Container container) found.addAll(components(container, type));
        }
        return found;
    }

    private static JTextField field(ModelConnectionPreferencesPanel panel, String label) {
        return components(panel, JLabel.class).stream().filter(l -> l.getText().equals(label))
                .map(l -> (JTextField) l.getLabelFor()).findFirst().orElseThrow();
    }

    private static void edit(ModelConnectionPreferencesPanel panel) {
        field(panel, "Model API endpoint").setText("http://localhost:9999/v1");
        field(panel, "Model").setText("local-model");
    }

    private static void layoutTree(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container nested) layoutTree(nested);
        }
    }

    private record Row(JComponent control, JComponent labelTarget) {}

    private static void assertTwoColumnLayout(ModelConnectionPreferencesPanel panel, List<Row> parameters) {
        var reference = new PreferencesLayoutPanel().addHelpTextComponent("reference");
        int rightColumn = -1;
        int labelEdge = -1;
        int previousHelpBottom = -1;
        int previousControlOrder = -1;
        for (var row : parameters) {
            var parameter = row.control();
            var label = components(panel, JLabel.class).stream().filter(l -> l.getLabelFor() == row.labelTarget()).findFirst().orElseThrow();
            assertTrue(label.getFont().isBold());
            assertEquals(SwingConstants.TRAILING, label.getHorizontalAlignment());
            assertFalse(label.isFocusable());
            String description = parameter.getAccessibleContext().getAccessibleDescription();
            assertNotNull("Each editable parameter needs accessible help", description);
            assertFalse(description.isBlank());
            var help = components(panel, JLabel.class).stream()
                    .filter(l -> description.equals(l.getAccessibleContext().getAccessibleName())).findFirst().orElseThrow();
            assertEquals(reference.getFont(), help.getFont());
            assertEquals(reference.getForeground(), help.getForeground());
            assertTrue(help.getFont().getSize2D() < parameter.getFont().getSize2D());
            assertFalse(help.isFocusable());
            var html = (javax.swing.text.View) help.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);
            assertNotNull(html);
            Rectangle controlBounds = SwingUtilities.convertRectangle(parameter.getParent(), parameter.getBounds(), panel);
            Rectangle labelBounds = SwingUtilities.convertRectangle(label.getParent(), label.getBounds(), panel);
            Rectangle helpBounds = SwingUtilities.convertRectangle(help.getParent(), help.getBounds(), panel);
            if (rightColumn < 0) { rightColumn = controlBounds.x; labelEdge = labelBounds.x + labelBounds.width; }
            assertEquals("Controls share the right column", rightColumn, controlBounds.x);
            assertEquals("Labels align toward the controls", labelEdge, labelBounds.x + labelBounds.width);
            assertTrue(labelEdge < rightColumn);
            assertEquals("Help stays in the control column", rightColumn, helpBounds.x);
            assertTrue(description, helpBounds.y >= controlBounds.y + controlBounds.height);
            assertTrue("Rows must not overlap", controlBounds.y >= previousHelpBottom);
            assertTrue("Help must fit a narrow dialog", helpBounds.x + helpBounds.width <= panel.getWidth());
            assertTrue("Wrapped help must not clip", html.getPreferredSpan(javax.swing.text.View.X_AXIS)
                    + help.getInsets().left + help.getInsets().right <= helpBounds.width);
            int labelBaseline = label.getBaseline(label.getWidth(), label.getHeight());
            int controlBaseline = parameter.getBaseline(parameter.getWidth(), parameter.getHeight());
            if (labelBaseline >= 0 && controlBaseline >= 0) {
                assertEquals("Native control baseline", controlBounds.y + controlBaseline, labelBounds.y + labelBaseline);
            }
            int order = parameter.getParent().getComponentZOrder(parameter);
            assertTrue("Keep logical control order", order > previousControlOrder);
            previousControlOrder = order;
            previousHelpBottom = helpBounds.y + helpBounds.height;
        }
    }

    @Test public void eachParameterHasSmallWrappedHelpBelowItWithoutTheDetailedPanelOrExampleDefaults() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            var panel = new ModelConnectionPreferencesPanel(store.settings, message -> fail(message));
            panel.initialise();
            try {
                var apiUrl = field(panel, "Model API endpoint");
                var model = field(panel, "Model");
                var key = components(panel, JPasswordField.class).getFirst();
                var timeout = components(panel, JSpinner.class).getFirst();
                var temperature = components(panel, JSpinner.class).get(1);
                var override = components(panel, JCheckBox.class).getFirst();
                assertSame("Checkbox and value share the Temperature row", override.getParent(), temperature.getParent());
                assertTrue(override.getParent().getComponentZOrder(override) < temperature.getParent().getComponentZOrder(temperature));
                assertFalse(components(panel, JLabel.class).stream().anyMatch(l -> "Options".equals(l.getText())));
                List<Row> parameters = List.of(new Row(apiUrl, apiUrl), new Row(model, model), new Row(key, key),
                        new Row(timeout, timeout), new Row((JComponent) temperature.getParent(), temperature));
                int previousFieldWidth = -1;
                for (int width : List.of(550, 850)) {
                    panel.setSize(width, 800);
                    layoutTree(panel);
                    assertTwoColumnLayout(panel, parameters);
                    Rectangle checkboxBounds = SwingUtilities.convertRectangle(override.getParent(), override.getBounds(), panel);
                    Rectangle valueBounds = SwingUtilities.convertRectangle(temperature.getParent(), temperature.getBounds(), panel);
                    assertTrue("Temperature value follows its checkbox", valueBounds.x >= checkboxBounds.x + checkboxBounds.width);
                    assertTrue("Checkbox and value occupy one line", valueBounds.y < checkboxBounds.y + checkboxBounds.height
                            && checkboxBounds.y < valueBounds.y + valueBounds.height);
                    assertTrue("Temperature group fits the right column", valueBounds.x + valueBounds.width <= panel.getWidth());
                    assertTrue("Right-column fields expand with available width", apiUrl.getWidth() > previousFieldWidth);
                    previousFieldWidth = apiUrl.getWidth();
                }
                assertNull(((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.CENTER));
                assertTrue(components(panel, JTextArea.class).isEmpty());
                assertEquals("Credential used to authenticate with the API. Optional for servers that do not require authentication.",
                        key.getAccessibleContext().getAccessibleDescription());
                assertNotEquals(0, key.getEchoChar());
                assertEquals("", apiUrl.getText()); assertEquals("", model.getText());
                assertEquals(0, key.getPassword().length);
                assertEquals(30, timeout.getValue()); assertEquals(0.0, temperature.getValue());
                assertFalse(override.isSelected()); assertFalse(temperature.isEnabled());
                assertTrue(store.persisted.isEmpty()); assertEquals(0, store.settings.revision());
            } finally { panel.dispose(); }
        });
    }

    @Test public void nativeDraftCancelApplyReloadAndSessionKeyLifecycle() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            var errors = new ArrayList<String>();
            var revisionEvents = new AtomicInteger();
            store.settings.addListener(revisionEvents::incrementAndGet);
            var cancelled = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            cancelled.initialise(); edit(cancelled);
            components(cancelled, JPasswordField.class).getFirst().setText(TEST_KEY);
            cancelled.dispose(); // Host Cancel disposes without applyChanges.
            assertTrue(store.persisted.isEmpty());
            assertEquals(0, store.settings.sessionKeyCopy().length);
            assertEquals(0, revisionEvents.get());

            var applied = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            applied.initialise(); edit(applied);
            var password = components(applied, JPasswordField.class).getFirst();
            assertNotEquals(0, password.getEchoChar());
            password.setText(TEST_KEY);
            var timeout = components(applied, JSpinner.class).getFirst();
            ((JSpinner.DefaultEditor) timeout.getEditor()).getTextField().setText("45");
            components(applied, JCheckBox.class).getFirst().doClick();
            components(applied, JSpinner.class).get(1).setValue(0.4);
            applied.applyChanges();
            assertTrue(errors.isEmpty());
            assertEquals(1, revisionEvents.get());
            assertEquals(45, store.settings.snapshot().timeout().toSeconds());
            assertEquals(Double.valueOf(0.4), store.settings.snapshot().temperature());
            assertEquals("http://localhost:9999/v1/", store.settings.values().endpoint());
            assertTrue(TEST_KEY.equals(store.settings.snapshot().apiKey()));
            assertFalse(store.settings.snapshot().toString().contains(TEST_KEY));
            assertEquals(Set.of("endpoint", "model", "timeoutSeconds", "useTemperature", "temperature"), store.persisted.keySet());
            assertFalse(store.persisted.values().stream().anyMatch(TEST_KEY::equals));
            applied.applyChanges(); // No edits: no reset of active chats.
            assertEquals(1, revisionEvents.get());
            applied.dispose();

            var restarted = new PreferencesModelConnectionSettings(store.preferences);
            assertEquals(store.settings.values(), restarted.values());
            assertNull(restarted.snapshot().apiKey()); // Non-secret preferences only survive a new application store.
            var reopened = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            reopened.initialise();
            var reopenedKey = components(reopened, JPasswordField.class).getFirst();
            assertTrue(Arrays.equals(TEST_KEY.toCharArray(), reopenedKey.getPassword()));
            reopenedKey.setText(""); reopened.dispose();
            assertTrue(TEST_KEY.equals(store.settings.snapshot().apiKey())); // Cancelling clear does not clear key.
            var cleared = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            cleared.initialise(); components(cleared, JPasswordField.class).getFirst().setText(""); cleared.applyChanges(); cleared.dispose();
            assertNull(store.settings.snapshot().apiKey());
            assertEquals(2, revisionEvents.get());
        });
    }

    @Test public void invalidDraftDoesNotChangePersistedSettingsKeyOrRevision() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            store.settings.apply(new ModelConnectionOptions("http://localhost/v1", "model", 30, null), TEST_KEY.toCharArray());
            var before = Map.copyOf(store.persisted);
            var errors = new ArrayList<String>();
            var panel = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            panel.initialise();
            field(panel, "Model API endpoint").setText("https://user:private@localhost/v1");
            components(panel, JPasswordField.class).getFirst().setText("replacement");
            panel.applyChanges();
            assertEquals(before, store.persisted);
            assertEquals(1, store.settings.revision());
            assertTrue(TEST_KEY.equals(store.settings.snapshot().apiKey()));
            assertEquals(1, errors.size());
            assertFalse(errors.getFirst().contains("private"));
            field(panel, "Model API endpoint").setText("http://localhost/v1");
            var spinner = components(panel, JSpinner.class).getFirst();
            ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField().setText("999");
            panel.applyChanges();
            assertEquals(before, store.persisted);
            assertEquals(2, errors.size());
            panel.dispose();
        });
    }

    @Test public void completeUrlsApplyAsCanonicalBasesAndExistingSavedBasesRemainValid() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            String base = "http://localhost:9999/proxy/v1/";
            store.preferences.putString("endpoint", base);
            store.preferences.putString("model", "local-model");
            var errors = new ArrayList<String>();
            assertEquals(base, store.settings.snapshot().baseUrl());
            var cancelled = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            cancelled.initialise();
            var apiUrl = field(cancelled, "Model API endpoint");
            assertEquals(base, apiUrl.getText());
            apiUrl.setText(base + "chat/completions/");
            cancelled.dispose();
            assertEquals(base, store.preferences.getString("endpoint", ""));
            assertEquals(0, store.settings.revision());

            var applied = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            applied.initialise();
            field(applied, "Model API endpoint").setText(base + "chat/completions/");
            applied.applyChanges();
            assertTrue(errors.isEmpty());
            assertEquals(base, store.preferences.getString("endpoint", ""));
            assertEquals(base, field(applied, "Model API endpoint").getText());
            assertEquals(base, new PreferencesModelConnectionSettings(store.preferences).snapshot().baseUrl());
            assertEquals(1, store.settings.revision());
            applied.dispose();
        });
    }

    @Test public void temperatureOverrideControlsEditingValidationPersistenceAndCancel() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            store.settings.apply(new ModelConnectionOptions("http://localhost/v1", "local-model", 30, null), new char[0]);
            var errors = new ArrayList<String>();
            var panel = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            panel.initialise();
            var override = components(panel, JCheckBox.class).getFirst();
            var temperature = components(panel, JSpinner.class).get(1);
            var editor = ((JSpinner.DefaultEditor) temperature.getEditor()).getTextField();
            assertFalse(override.isSelected()); assertFalse(temperature.isEnabled()); assertFalse(editor.isEnabled());
            override.doClick();
            assertTrue(temperature.isEnabled()); assertTrue(editor.isEnabled());
            temperature.setValue(0.4);
            override.doClick();
            assertFalse(temperature.isEnabled()); assertFalse(editor.isEnabled());
            assertEquals(Double.valueOf(0.4), temperature.getValue());
            override.doClick();
            assertEquals(Double.valueOf(0.4), temperature.getValue());
            panel.applyChanges(); panel.dispose();
            assertTrue(errors.isEmpty());
            assertTrue(store.preferences.getBoolean("useTemperature", false));
            assertEquals(Double.valueOf(0.4), store.settings.snapshot().temperature());
            long revision = store.settings.revision();

            var cancelled = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            cancelled.initialise();
            assertTrue(components(cancelled, JCheckBox.class).getFirst().isSelected());
            assertTrue(components(cancelled, JSpinner.class).get(1).isEnabled());
            components(cancelled, JCheckBox.class).getFirst().doClick();
            cancelled.dispose();
            assertEquals(revision, store.settings.revision());
            assertEquals(Double.valueOf(0.4), store.settings.snapshot().temperature());

            var invalid = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            invalid.initialise();
            components(invalid, JSpinner.class).get(1).setValue(2.1);
            invalid.applyChanges();
            assertEquals(1, errors.size());
            assertEquals(revision, store.settings.revision());
            assertEquals(Double.valueOf(0.4), store.settings.snapshot().temperature());
            components(invalid, JCheckBox.class).getFirst().doClick();
            invalid.applyChanges(); invalid.dispose(); // Disabled invalid drafts must not become explicit model options.
            assertEquals(1, errors.size());
            assertFalse(store.preferences.getBoolean("useTemperature", true));
            assertNull(store.settings.snapshot().temperature());
            var reopened = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            reopened.initialise();
            assertFalse(components(reopened, JCheckBox.class).getFirst().isSelected());
            assertFalse(components(reopened, JSpinner.class).get(1).isEnabled());
            reopened.dispose();
        });
    }

    @Test public void appliedTemperatureOverrideIsOmittedOrIncludedInActualLocalClientRequests() throws Exception {
        var requests = new CopyOnWriteArrayList<com.fasterxml.jackson.databind.JsonNode>();
        var errors = new CopyOnWriteArrayList<String>();
        var json = ToolJsonConfiguration.createJsonMapper();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requests.add(json.readTree(exchange.getRequestBody()));
            byte[] body = ("{\"id\":\"local-temperature-test\",\"object\":\"chat.completion\",\"model\":\"local-model\","
                    + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();
        var store = new Store();
        store.preferences.putString("endpoint", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        store.preferences.putString("model", "local-model");
        store.preferences.putBoolean("useTemperature", false);
        store.preferences.putDouble("temperature", 0.9); // A stale stored value must not override the unchecked state.
        var registry = mock(ToolRegistry.class);
        when(registry.listTools()).thenReturn(List.of());
        var panel = new AtomicReference<ModelConnectionPreferencesPanel>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.set(new ModelConnectionPreferencesPanel(store.settings, errors::add));
                panel.get().initialise();
                assertFalse(components(panel.get(), JSpinner.class).get(1).isEnabled());
            });
            assertTrue(requests.isEmpty());
            try (var conversation = OntologyChatConversation.create(store.settings.snapshot(), registry, () -> true)) {
                assertEquals("ok", conversation.reply("local temperature check"));
            }
            assertFalse(requests.getLast().has("temperature"));
            SwingUtilities.invokeAndWait(() -> {
                components(panel.get(), JCheckBox.class).getFirst().doClick();
                components(panel.get(), JSpinner.class).get(1).setValue(0.6);
                panel.get().applyChanges();
            });
            assertEquals(1, requests.size()); // Applying preferences does not request inference.
            try (var conversation = OntologyChatConversation.create(store.settings.snapshot(), registry, () -> true)) {
                assertEquals("ok", conversation.reply("local temperature check"));
            }
            assertEquals(0.6, requests.getLast().path("temperature").asDouble(), 0.0);
            SwingUtilities.invokeAndWait(() -> {
                components(panel.get(), JCheckBox.class).getFirst().doClick();
                assertEquals(Double.valueOf(0.6), components(panel.get(), JSpinner.class).get(1).getValue());
                panel.get().applyChanges();
            });
            assertEquals(2, requests.size());
            try (var conversation = OntologyChatConversation.create(store.settings.snapshot(), registry, () -> true)) {
                assertEquals("ok", conversation.reply("local temperature check"));
            }
            assertEquals(3, requests.size());
            assertFalse(requests.getLast().has("temperature"));
            assertTrue(errors.isEmpty());
        } finally {
            SwingUtilities.invokeAndWait(() -> { if (panel.get() != null) panel.get().dispose(); });
            server.stop(0);
        }
    }

    @Test public void persistenceErrorsNeverEchoBackendDiagnostics() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            doThrow(new IllegalArgumentException(TEST_KEY)).when(store.preferences).putString(eq("endpoint"), anyString());
            var errors = new ArrayList<String>();
            var panel = new ModelConnectionPreferencesPanel(store.settings, errors::add);
            panel.initialise(); edit(panel);
            components(panel, JPasswordField.class).getFirst().setText(TEST_KEY);
            panel.applyChanges();
            assertEquals(1, errors.size());
            assertFalse(errors.getFirst().contains(TEST_KEY));
            assertTrue(store.persisted.isEmpty());
            assertEquals(0, store.settings.revision());
            assertEquals(0, store.settings.sessionKeyCopy().length);
            panel.dispose();
        });
    }

    @Test public void secretCopiesAndImmutableConnectionSnapshotsDoNotAlias() {
        var store = new Store();
        char[] key = TEST_KEY.toCharArray();
        store.settings.apply(new ModelConnectionOptions("http://localhost/v1", "model", 30, null), key);
        Arrays.fill(key, 'x');
        char[] copy = store.settings.sessionKeyCopy(); Arrays.fill(copy, 'x');
        var previous = store.settings.snapshot();
        store.settings.apply(new ModelConnectionOptions("http://localhost/other", "other", 40, 0.1), new char[0]);
        assertTrue(TEST_KEY.equals(previous.apiKey()));
        assertEquals("model", previous.model());
        assertNull(store.settings.snapshot().apiKey());
    }
}
