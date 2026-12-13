package org.protege.ai.chat.plugin.preferences;

import org.junit.Test;
import org.protege.editor.core.prefs.Preferences;

import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ChatPreferencesPanelTest {
    private static final String TEST_KEY = "synthetic-session-only";

    private static class Store {
        final Map<String, Object> persisted = new HashMap<>();
        final Preferences preferences = mock(Preferences.class, call -> {
            String name = call.getMethod().getName();
            if (name.startsWith("put")) { persisted.put(call.getArgument(0), call.getArgument(1)); return null; }
            if (name.startsWith("get")) return persisted.getOrDefault(call.getArgument(0), call.getArgument(1));
            return null;
        });
        final ChatSettings settings = new ChatSettings(preferences);
    }

    private static <T extends Component> List<T> components(Container root, Class<T> type) {
        var found = new ArrayList<T>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) found.add(type.cast(child));
            if (child instanceof Container container) found.addAll(components(container, type));
        }
        return found;
    }

    private static JTextField field(ChatPreferencesPanel panel, String label) {
        return components(panel, JLabel.class).stream().filter(l -> l.getText().equals(label))
                .map(l -> (JTextField) l.getLabelFor()).findFirst().orElseThrow();
    }

    private static void edit(ChatPreferencesPanel panel) {
        field(panel, "API URL (base or full chat/completions)").setText("http://localhost:9999/v1");
        field(panel, "Model identifier").setText("local-model");
    }

    @Test public void nativeDraftCancelApplyReloadAndSessionKeyLifecycle() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            var errors = new ArrayList<String>();
            var revisionEvents = new AtomicInteger();
            store.settings.addListener(revisionEvents::incrementAndGet);
            var cancelled = new ChatPreferencesPanel(store.settings, errors::add);
            cancelled.initialise(); edit(cancelled);
            components(cancelled, JPasswordField.class).getFirst().setText(TEST_KEY);
            cancelled.dispose(); // Host Cancel disposes without applyChanges.
            assertTrue(store.persisted.isEmpty());
            assertEquals(0, store.settings.sessionKeyCopy().length);
            assertEquals(0, revisionEvents.get());

            var applied = new ChatPreferencesPanel(store.settings, errors::add);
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

            var restarted = new ChatSettings(store.preferences);
            assertEquals(store.settings.values(), restarted.values());
            assertNull(restarted.snapshot().apiKey()); // Non-secret preferences only survive a new application store.
            var reopened = new ChatPreferencesPanel(store.settings, errors::add);
            reopened.initialise();
            var reopenedKey = components(reopened, JPasswordField.class).getFirst();
            assertTrue(Arrays.equals(TEST_KEY.toCharArray(), reopenedKey.getPassword()));
            reopenedKey.setText(""); reopened.dispose();
            assertTrue(TEST_KEY.equals(store.settings.snapshot().apiKey())); // Cancelling clear does not clear key.
            var cleared = new ChatPreferencesPanel(store.settings, errors::add);
            cleared.initialise(); components(cleared, JPasswordField.class).getFirst().setText(""); cleared.applyChanges(); cleared.dispose();
            assertNull(store.settings.snapshot().apiKey());
            assertEquals(2, revisionEvents.get());
        });
    }

    @Test public void invalidDraftDoesNotChangePersistedSettingsKeyOrRevision() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            store.settings.apply(new ChatSettings.Values("http://localhost/v1", "model", 30, null), TEST_KEY.toCharArray());
            var before = Map.copyOf(store.persisted);
            var errors = new ArrayList<String>();
            var panel = new ChatPreferencesPanel(store.settings, errors::add);
            panel.initialise();
            field(panel, "API URL (base or full chat/completions)").setText("https://user:private@localhost/v1");
            components(panel, JPasswordField.class).getFirst().setText("replacement");
            panel.applyChanges();
            assertEquals(before, store.persisted);
            assertEquals(1, store.settings.revision());
            assertTrue(TEST_KEY.equals(store.settings.snapshot().apiKey()));
            assertEquals(1, errors.size());
            assertFalse(errors.getFirst().contains("private"));
            field(panel, "API URL (base or full chat/completions)").setText("http://localhost/v1");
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
            var cancelled = new ChatPreferencesPanel(store.settings, errors::add);
            cancelled.initialise();
            var apiUrl = field(cancelled, "API URL (base or full chat/completions)");
            assertEquals(base, apiUrl.getText());
            apiUrl.setText(base + "chat/completions/");
            cancelled.dispose();
            assertEquals(base, store.preferences.getString("endpoint", ""));
            assertEquals(0, store.settings.revision());

            var applied = new ChatPreferencesPanel(store.settings, errors::add);
            applied.initialise();
            field(applied, "API URL (base or full chat/completions)").setText(base + "chat/completions/");
            applied.applyChanges();
            assertTrue(errors.isEmpty());
            assertEquals(base, store.preferences.getString("endpoint", ""));
            assertEquals(base, field(applied, "API URL (base or full chat/completions)").getText());
            assertEquals(base, new ChatSettings(store.preferences).snapshot().baseUrl());
            assertEquals(1, store.settings.revision());
            applied.dispose();
        });
    }

    @Test public void persistenceErrorsNeverEchoBackendDiagnostics() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var store = new Store();
            doThrow(new IllegalArgumentException(TEST_KEY)).when(store.preferences).putString(eq("endpoint"), anyString());
            var errors = new ArrayList<String>();
            var panel = new ChatPreferencesPanel(store.settings, errors::add);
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
        store.settings.apply(new ChatSettings.Values("http://localhost/v1", "model", 30, null), key);
        Arrays.fill(key, 'x');
        char[] copy = store.settings.sessionKeyCopy(); Arrays.fill(copy, 'x');
        var previous = store.settings.snapshot();
        store.settings.apply(new ChatSettings.Values("http://localhost/other", "other", 40, 0.1), new char[0]);
        assertTrue(TEST_KEY.equals(previous.apiKey()));
        assertEquals("model", previous.model());
        assertNull(store.settings.snapshot().apiKey());
    }
}
