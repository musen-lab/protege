package org.protege.ai.core.plugin;

import org.eclipse.core.runtime.IExtension;
import org.protege.editor.core.plugin.AbstractPluginLoader;
import org.protege.editor.owl.OWLEditorKit;

import javax.annotation.Nonnull;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * A loader for agent tool extensions contributed to Protégé's {@code AgentTool}
 * extension point.
 *
 * <p>Each discovered extension becomes a plugin descriptor associated with an ontology
 * editor window. Discovery does not create or initialize tools; the registry requests
 * tool instances from these descriptors during registration.
 */
public final class AgentToolPluginLoader extends AbstractPluginLoader<AgentToolPlugin<?>> {

    private final OWLEditorKit editorKit;

    /**
     * Creates a loader whose plugin descriptors will supply the given editor kit
     * to their tool factories.
     *
     * @param editorKit the ontology editor window for which tools will be created
     */
    public AgentToolPluginLoader(@Nonnull OWLEditorKit editorKit) {
        super(AgentToolPlugin.PLUGIN_ID, AgentToolPlugin.EXTENSION_POINT_ID);
        this.editorKit = checkNotNull(editorKit, "OWLEditorKit cannot be null");
    }

    /**
     * Wraps a discovered extension in a descriptor that can create tools for this window.
     *
     * @param extension the extension declaring a tool factory
     * @return the plugin descriptor associated with this loader's editor kit
     */
    @Override
    protected AgentToolPlugin<?> createInstance(IExtension extension) {
        return new AgentToolPlugin<>(extension, editorKit);
    }
}
