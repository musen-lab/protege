package org.protege.ai.core;

import org.protege.editor.owl.OWLEditorKit;

import java.util.Objects;

/** Retrieves the registry installed eagerly by the ontology window's registry hook. */
public final class AgentToolServices {
    private AgentToolServices() {}

    /**
     * Retrieves the existing registry on Swing's thread, after its hook has started.
     * Never creates a registry. Hook ordering is unspecified; an earlier hook must
     * defer access until the registry is installed. Tool startup callbacks can retrieve
     * the same registry while its catalog is still being populated.
     */
    public static AgentToolRegistry getRegistry(OWLEditorKit editorKit) {
        Objects.requireNonNull(editorKit);
        var existing = editorKit.get(AgentToolRegistry.ID);
        if (!(existing instanceof AgentToolRegistry registry)) {
            throw new IllegalStateException("The agent tool registry is not initialized for this window; "
                    + "access it after the registry hook has started");
        }
        registry.requireAvailable();
        return registry;
    }

}
