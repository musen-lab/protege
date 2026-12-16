package org.protege.ai.core;

import org.protege.editor.owl.OWLEditorKit;

import javax.annotation.Nonnull;
import java.util.Objects;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * An access point for the agent tool registry associated with a Protégé window.
 *
 * <p>The window's registry hook creates and owns the registry. This class provides
 * access to that existing instance without creating or initializing another registry.
 */
public final class AgentToolServices {

    private AgentToolServices() {}

    /**
     * Retrieves the window's registry so callers can discover and look up agent tools.
     *
     * <p>Call this method on Swing's event dispatch thread after the registry hook has
     * started. Hook ordering is unspecified, so an earlier hook must defer access until
     * the registry is installed. Tool startup callbacks can retrieve the same registry
     * while its catalog is still being populated.
     *
     * @param editorKit the ontology editor window whose registry is needed
     * @return the existing registry associated with the window
     * @throws NullPointerException if {@code editorKit} is null
     * @throws IllegalStateException if the registry is not installed, its hook has not
     *         started, or the registry is closed
     */
    public static AgentToolRegistry getRegistry(@Nonnull OWLEditorKit editorKit) {
        checkNotNull(editorKit, "OWLEditorKit cannot be null");
        var existing = editorKit.get(AgentToolRegistry.ID);
        if (!(existing instanceof AgentToolRegistry registry)) {
            throw new IllegalStateException("The agent tool registry is not initialized for this window; "
                    + "access it after the registry hook has started");
        }
        registry.requireAvailable();
        return registry;
    }
}
