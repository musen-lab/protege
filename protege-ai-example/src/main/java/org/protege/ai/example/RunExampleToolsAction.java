package org.protege.ai.example;

import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.JsonToolService;
import org.protege.ai.core.AgentToolServices;
import org.protege.editor.owl.ui.action.ProtegeOWLAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;
import java.awt.event.ActionEvent;
import java.util.concurrent.ExecutionException;

/** A small caller demonstrating discovery and invocation through the window's JSON service. */
public final class RunExampleToolsAction extends ProtegeOWLAction {

    private static final Logger logger = LoggerFactory.getLogger(RunExampleToolsAction.class);

    private JsonToolService jsonTools;
    private SwingWorker<String, Void> worker;
    private boolean disposed;

    @Override
    public void initialise() {
        // Menu initialisation runs on Swing's thread. Keep the window's shared service.
        jsonTools = AgentToolServices.getJsonTools(getOWLEditorKit());
    }

    @Override
    public void actionPerformed(ActionEvent event) {
        if (disposed || worker != null) {
            return;
        }
        setEnabled(false);
        worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() {
                return runExamples(jsonTools);
            }

            @Override
            protected void done() {
                try {
                    if (disposed || isCancelled()) {
                        return;
                    }
                    var text = new JTextArea(get(), 20, 76);
                    text.setEditable(false);
                    text.setCaretPosition(0);
                    JOptionPane.showMessageDialog(getOWLWorkspace(), new JScrollPane(text),
                            "Example tool results", JOptionPane.PLAIN_MESSAGE);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    logger.error("Could not run example tools", e.getCause());
                    JOptionPane.showMessageDialog(getOWLWorkspace(),
                            "Could not run the examples. See the application log for details.",
                            "Example tools", JOptionPane.ERROR_MESSAGE);
                } finally {
                    worker = null;
                    setEnabled(!disposed);
                }
            }
        };
        worker.execute();
    }

    static String runExamples(JsonToolService jsonTools) {
        var report = new StringBuilder("These examples do not change the ontology.\n"
                + "Counts use the active ontology when the call runs, excluding imports.\n"
                + "The class reference uses a fixed IRI; it need not exist in the ontology.\n");
        appendResult(report, jsonTools, "example_ontology_counts", "{}");
        appendResult(report, jsonTools, "example_class_reference", "\"https://example.org/Pizza\"");
        return report.toString();
    }

    private static void appendResult(StringBuilder report, JsonToolService jsonTools,
                                     String name, String input) {
        var result = jsonTools.execute(name, input);
        report.append("\n").append(name).append("\nInput JSON: ").append(input)
                .append("\nStatus: ").append(result.status()).append("\n");
        if (result instanceof AgentToolResult.Success<?> success) {
            report.append("Java result: ").append(success.value())
                    .append("\nResult JSON: ").append(success.json()).append("\n");
        } else {
            report.append("Error: ").append(result.content()).append("\n");
        }
    }

    @Override
    public void dispose() {
        disposed = true;
        setEnabled(false);
        if (worker != null) {
            // Suppress the dialog without interrupting a tool already running.
            worker.cancel(false);
        }
        // The editor kit owns the shared service and disposes it when the window closes.
    }
}
