package org.protege.ai.chat.plugin.preferences;

import org.protege.ai.chat.agent.ModelConnection;
import org.protege.editor.core.prefs.Preferences;
import org.protege.editor.core.prefs.PreferencesManager;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Plugin-owned application settings only; conversations and Swing components are never shared here. */
public final class ChatSettings {
    public record Values(String endpoint, String model, int timeoutSeconds, Double temperature) {}
    private final Preferences preferences;
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private char[] sessionKey = new char[0];
    private long revision;

    private static final class Application {
        static final ChatSettings INSTANCE = new ChatSettings(PreferencesManager.getInstance()
                .getPreferencesForSet("org.protege.ai.chat", "connection"));
    }
    public static ChatSettings application() { return Application.INSTANCE; }
    ChatSettings(Preferences preferences) { this.preferences = Objects.requireNonNull(preferences); }

    public synchronized Values values() {
        return new Values(preferences.getString("endpoint", ""), preferences.getString("model", ""),
                preferences.getInt("timeoutSeconds", 30),
                preferences.getBoolean("useTemperature", false) ? preferences.getDouble("temperature", 0) : null);
    }

    public synchronized char[] sessionKeyCopy() { return sessionKey.clone(); }
    public synchronized long revision() { return revision; }

    public synchronized ModelConnection snapshot() {
        var value = values();
        return new ModelConnection(value.endpoint(), value.model(), value.timeoutSeconds(), value.temperature(), sessionKey);
    }

    public void apply(Values value, char[] key) {
        var validated = new ModelConnection(value.endpoint(), value.model(), value.timeoutSeconds(), value.temperature(), key);
        synchronized (this) {
            preferences.putString("endpoint", validated.baseUrl());
            preferences.putString("model", validated.model());
            preferences.putInt("timeoutSeconds", value.timeoutSeconds());
            preferences.putBoolean("useTemperature", value.temperature() != null);
            preferences.putDouble("temperature", value.temperature() == null ? 0 : value.temperature());
            Arrays.fill(sessionKey, '\0');
            sessionKey = validated.apiKey() == null ? new char[0] : validated.apiKey().toCharArray();
            revision++;
        }
        listeners.forEach(Runnable::run);
    }

    public void addListener(Runnable listener) { listeners.add(Objects.requireNonNull(listener)); }
    public void removeListener(Runnable listener) { listeners.remove(listener); }
}
