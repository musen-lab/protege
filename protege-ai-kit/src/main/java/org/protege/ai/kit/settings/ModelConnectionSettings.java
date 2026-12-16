package org.protege.ai.kit.settings;

import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.internal.PreferencesModelConnectionSettings;

public interface ModelConnectionSettings {

    static ModelConnectionSettings application() {
        return PreferencesModelConnectionSettings.application();
    }

    ModelConnectionOptions values();

    ModelConnection snapshot();

    long revision();

    char[] sessionKeyCopy();

    void apply(ModelConnectionOptions value, char[] key);

    void addListener(Runnable listener);

    void removeListener(Runnable listener);
}
