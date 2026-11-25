package org.protege.ai.core.query;

import org.protege.editor.owl.OWLEditorKit;
import org.semanticweb.owlapi.model.OWLOntology;

import javax.swing.SwingUtilities;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** Reads the window's selection on the Swing thread before a query does its work. */
final class ActiveOntology {

    private ActiveOntology() {
    }

    static Supplier<OWLOntology> forWindow(OWLEditorKit editorKit) {
        var model = editorKit.getOWLModelManager();
        return () -> {
            if (SwingUtilities.isEventDispatchThread()) {
                return model.getActiveOntology();
            }
            var selected = new AtomicReference<OWLOntology>();
            try {
                SwingUtilities.invokeAndWait(() -> selected.set(model.getActiveOntology()));
            } catch (InterruptedException exception) {
                // QueryContext checks the flag before interpreting a missing selection.
                Thread.currentThread().interrupt();
                return null;
            } catch (InvocationTargetException exception) {
                throw new IllegalStateException("Could not read the active ontology", exception.getCause());
            }
            return selected.get();
        };
    }
}
