package org.protege.ai.core.plugin;

import org.eclipse.core.runtime.IExtension;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.core.plugin.AbstractProtegePlugin;
import org.protege.editor.core.plugin.ExtensionInstantiator;
import org.protege.editor.owl.OWLEditorKit;

import javax.annotation.Nonnull;
import java.util.Objects;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * A descriptor for an agent tool extension that creates tools for an ontology editor window.
 *
 * <p>The extension's {@code class} property identifies an {@link AgentToolFactory}.
 * This descriptor loads and caches that factory when first needed, then uses it to
 * create tools with the window's dependencies. The registry manages the returned
 * tools' initialization and disposal.
 *
 * @param <I> the input record type accepted by the contributed tool
 */
public class AgentToolPlugin<I extends Record> extends AbstractProtegePlugin<AgentTool<I>> {

    public static final String PLUGIN_ID = "org.protege.ai.core";
    public static final String EXTENSION_POINT_ID = "AgentTool";

    private final OWLEditorKit editorKit;
    private AgentToolFactory<I> factory;   // Lazily initialized and reused across tool creations.

    /**
     * Associates a tool extension with the editor window its factory will receive.
     *
     * @param extension the extension declaring the tool factory
     * @param editorKit the ontology editor window for which tools will be created
     */
    public AgentToolPlugin(@Nonnull IExtension extension, @Nonnull OWLEditorKit editorKit) {
        super(extension);
        this.editorKit = checkNotNull(editorKit, "OWLEditorKit cannot be null");
    }

    /**
     * Creates a tool through the contributed factory, supplying this descriptor's
     * editor kit.
     *
     * <p>The factory is reused across calls. The returned tool is not initialized
     * here; the registry validates and initializes it during registration.
     *
     * @return the tool supplied by the factory; never null
     * @throws ClassNotFoundException if the factory class cannot be found
     * @throws IllegalAccessException if the factory cannot be accessed
     * @throws InstantiationException if the factory cannot be instantiated
     * @throws IllegalArgumentException if the factory class property is missing or
     *         the loaded class does not implement {@link AgentToolFactory}
     * @throws IllegalStateException if the factory fails to create a tool or returns null
     */
    @Override
    public AgentTool<I> newInstance() throws ClassNotFoundException, IllegalAccessException, InstantiationException {
        AgentToolFactory<I> toolFactory = getFactory();
        try {
            return Objects.requireNonNull(toolFactory.createTool(editorKit), "Tool factory returned null");
        } catch (Exception e) {
            throw new IllegalStateException("Could not create tool from factory: " + getId(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private synchronized AgentToolFactory<I> getFactory()
            throws ClassNotFoundException, IllegalAccessException, InstantiationException {
        if (factory == null) {
            String className = getPluginProperty("class");
            if (className == null || className.isBlank()) {
                throw new IllegalArgumentException("Tool factory class must not be blank");
            }
            Object instance = new ExtensionInstantiator<>(extension).instantiate();
            if (!(instance instanceof AgentToolFactory<?>)) {
                throw new IllegalArgumentException("Tool factory class must implement AgentToolFactory: " + className);
            }
            factory = (AgentToolFactory<I>) instance;
        }
        return factory;
    }
}
