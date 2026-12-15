package org.protege.ai.kit.settings.internal;

import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.ModelConnectionOptions;
import org.protege.ai.kit.settings.ModelConnectionSettings;
import org.protege.editor.core.prefs.Preferences;
import org.protege.editor.core.prefs.PreferencesManager;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Application configuration only; never owns conversations, clients, tools or UI. Not OSGi-exported. */
public final class PreferencesModelConnectionSettings implements ModelConnectionSettings {
    private final Preferences preferences;
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private char[] sessionKey = new char[0];
    private long revision;

    private static final class Application {
        static final ModelConnectionSettings INSTANCE = new PreferencesModelConnectionSettings(PreferencesManager.getInstance()
                .getPreferencesForSet("org.protege.ai.chat", "connection"));
    }
    public static ModelConnectionSettings application() { return Application.INSTANCE; }
    public PreferencesModelConnectionSettings(Preferences preferences) { this.preferences = Objects.requireNonNull(preferences); }

    public synchronized ModelConnectionOptions values() {
        return new ModelConnectionOptions(preferences.getString("endpoint", ""), preferences.getString("model", ""),
                preferences.getInt("timeoutSeconds", 30),
                preferences.getBoolean("useTemperature", false) ? preferences.getDouble("temperature", 0) : null);
    }

    public synchronized char[] sessionKeyCopy() { return sessionKey.clone(); }
    public synchronized long revision() { return revision; }

    public synchronized ModelConnection snapshot() {
        var value = values();
        return new ModelConnection(value.endpoint(), value.model(), value.timeoutSeconds(), value.temperature(), sessionKey);
    }

    public void apply(ModelConnectionOptions value, char[] key) {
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
