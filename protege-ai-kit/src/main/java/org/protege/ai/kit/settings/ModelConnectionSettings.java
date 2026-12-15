package org.protege.ai.kit.settings;

import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.internal.PreferencesModelConnectionSettings;

/**
 * Application-shared model configuration, not a conversation or client service.
 * Obtain at plugin composition and inject this interface or immutable snapshots.
 * Each consumer owns its sessions, histories, tools, resources and invalidation guards.
 * Only non-secret options persist. Optional credentials are copied and kept in memory
 * for this application session; trusted plugins can access them. Diagnostics must not log them.
 */
public interface ModelConnectionSettings {
    /** Returns the same application instance to every plugin; does not contact a provider. */
    static ModelConnectionSettings application() { return PreferencesModelConnectionSettings.application(); }

    /** Non-secret options; may be unconfigured until the user applies valid settings. */
    ModelConnectionOptions values();

    /** Locally validates and copies the current configuration; never makes a network request. */
    ModelConnection snapshot();

    /** Monotonically increases after each successful apply, before callbacks run. */
    long revision();

    /** Caller-owned credential copy, empty if unset. Clear the returned array after use. */
    char[] sessionKeyCopy();

    /** Validates before changing state; null/empty key clears the session credential. */
    void apply(ModelConnectionOptions value, char[] key);

    /**
     * Callbacks run synchronously on the applying thread after state/revision publication,
     * outside the settings lock. Consumers must marshal UI work and invalidate their own
     * sessions safely. Callbacks should not throw. Remove the same listener on disposal.
     */
    void addListener(Runnable listener);

    /** Unsubscribes future notifications; an already executing callback may still finish. */
    void removeListener(Runnable listener);
}
