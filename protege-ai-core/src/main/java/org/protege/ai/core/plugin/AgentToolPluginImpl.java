package org.protege.ai.core.plugin;

import org.eclipse.core.runtime.IExtension;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.core.plugin.AbstractProtegePlugin;
import org.protege.editor.core.plugin.ExtensionInstantiator;
import org.protege.editor.owl.OWLEditorKit;

import java.util.Objects;

/** Loads a contributed factory through its bundle and creates configured tool instances. */
public final class AgentToolPluginImpl<I, O> extends AbstractProtegePlugin<AgentTool<I, O>> implements AgentToolPlugin<I, O> {

    private final OWLEditorKit editorKit;
    private AgentToolFactory<I, O> factory;

    public AgentToolPluginImpl(IExtension extension, OWLEditorKit editorKit) {
        super(extension);
        this.editorKit = editorKit;
    }

    @Override
    public AgentTool<I, O> newInstance() throws ClassNotFoundException, IllegalAccessException, InstantiationException {
        AgentToolFactory<I, O> creator = getFactory();
        try {
            return Objects.requireNonNull(creator.createTool(editorKit), "Tool factory returned null");
        } catch (Exception e) {
            throw new IllegalStateException("Could not create tool from factory: " + getId(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private synchronized AgentToolFactory<I, O> getFactory()
            throws ClassNotFoundException, IllegalAccessException, InstantiationException {
        if (factory == null) {
            String className = getPluginProperty("class");
            if (className == null || className.isBlank()) {
                throw new IllegalArgumentException("Tool factory class must not be blank");
            }
            Object instance = new ExtensionInstantiator<>(extension).instantiate();
            if (!(instance instanceof AgentToolFactory<?, ?>)) {
                throw new IllegalArgumentException("Tool factory class must implement AgentToolFactory: " + className);
            }
            factory = (AgentToolFactory<I, O>) instance;
        }
        return factory;
    }
}
