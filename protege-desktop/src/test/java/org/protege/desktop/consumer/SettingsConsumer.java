package org.protege.desktop.consumer;

import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.ModelConnectionSettings;

import java.util.ArrayList;
import java.util.List;

/** Third-party-style bundle: imports only the exported settings/model packages, never kit chat/UI/SDK. */
public final class SettingsConsumer implements AutoCloseable {
    private final ModelConnectionSettings settings = ModelConnectionSettings.application();
    private final List<String> ownHistory = new ArrayList<>();
    private final Runnable changed = ownHistory::clear;

    public SettingsConsumer() { settings.addListener(changed); }
    public ModelConnectionSettings settings() { return settings; }
    public ModelConnection configuration() { return settings.snapshot(); }
    public void remember(String message) { ownHistory.add(message); }
    public List<String> history() { return List.copyOf(ownHistory); }
    @Override public void close() { settings.removeListener(changed); }
}
