package org.protege.editor.owl.ui.declaration;

import org.protege.editor.owl.model.declaration.detection.DeclarationChecker;
import org.protege.editor.owl.model.declaration.DeclarationReport;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.protege.editor.owl.model.event.EventType;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.protege.editor.owl.ui.action.ProtegeOWLAction;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Checks the active ontology and its import closure for missing and misplaced entity declarations
 * on demand, then shows the findings in a report dialog.
 *
 * <p>Unlike the save-time warning, this action always runs both checks: it does not consult the
 * Axioms preferences that would otherwise skip them. Checking and preparing report rows run off
 * the UI thread and change no preference or ontology. When the active ontology changes, an
 * information dialog lets the user acknowledge a restart before the non-modal report reopens.
 * The report offers resolution actions, and check failures are surfaced as errors.
 *
 * @author Josef Hardi
 */
public class CheckDeclarationsAction extends ProtegeOWLAction {

    private static final Logger logger = LoggerFactory.getLogger(CheckDeclarationsAction.class);

    private SwingWorker<DeclarationCheckTableModel.ReportData, Void> checkWorker;
    private final Map<JDialog, OWLOntology> reportDialogs = new HashMap<>();
    private boolean disposed;
    private boolean restartPromptOpen;
    private boolean restartRequested;
    private final OWLModelManagerListener modelListener = event -> {
        if (!disposed && event.isType(EventType.ACTIVE_ONTOLOGY_CHANGED)) {
            requestCloseStaleReports(getOWLModelManager().getActiveOntology());
        }
        requestEnabledUpdate();
    };
    private final OWLOntologyChangeListener contentListener = changes -> requestEnabledUpdate();

    @Override
    public void actionPerformed(ActionEvent e) {
        if (disposed || restartPromptOpen || checkWorker != null || !hasCheckableOntology()) {
            updateEnabledState();
            return;
        }
        OWLOntology ontology = getOWLModelManager().getActiveOntology();
        AtomicBoolean changed = new AtomicBoolean();
        OWLOntologyChangeListener listener = changes -> changed.set(true);
        OWLOntologyManager manager = getOWLModelManager().getOWLOntologyManager();
        manager.addOntologyChangeListener(listener);
        setEnabled(false);
        checkWorker = new SwingWorker<DeclarationCheckTableModel.ReportData, Void>() {
            @Override
            protected DeclarationCheckTableModel.ReportData doInBackground() {
                DeclarationReport report = DeclarationChecker.forcingAllChecks().check(ontology);
                return DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report));
            }

            @Override
            protected void done() {
                try {
                    if (disposed || isCancelled()) {
                        return;
                    }
                    DeclarationCheckTableModel.ReportData rows = get();
                    if (!hasCheckableOntology()) {
                        return;
                    }
                    if (changed.get() || getOWLModelManager().getActiveOntology() != ontology) {
                        throw new IllegalStateException("The ontologies changed during the check. Run the check again.");
                    }
                    JDialog dialog = showReport(rows);
                    if (dialog.isDisplayable()) {
                        reportDialogs.put(dialog, ontology);
                        dialog.addWindowListener(new WindowAdapter() {
                            @Override
                            public void windowClosed(WindowEvent event) {
                                reportDialogs.remove(dialog);
                            }
                        });
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    showFailure(ex);
                } catch (ExecutionException ex) {
                    showFailure(ex.getCause());
                } catch (RuntimeException ex) {
                    showFailure(ex);
                } finally {
                    manager.removeOntologyChangeListener(listener);
                    checkWorker = null;
                    updateEnabledState();
                    restartCheckIfReady();
                }
            }
        };
        checkWorker.execute();
    }

    JDialog showReport(DeclarationCheckTableModel.ReportData report) {
        return DeclarationCheckReportPanel.showDialog(getOWLEditorKit(), report);
    }

    private void showFailure(Throwable error) {
        logger.error("The entity declaration check failed", error);
        JOptionPane.showMessageDialog(getOWLWorkspace(),
                "The entity declaration check failed:\n" + error.getMessage(),
                DeclarationCheckReportPanel.TITLE, JOptionPane.ERROR_MESSAGE);
    }

    private boolean hasCheckableOntology() {
        OWLOntology ontology = getOWLModelManager().getActiveOntology();
        return ontology != null && getOWLModelManager().getOntologies().contains(ontology) && !ontology.isEmpty();
    }

    private void requestCloseStaleReports(OWLOntology activeOntology) {
        Runnable closeReports = () -> {
            boolean closedReport = false;
            Component parent = null;
            for (Map.Entry<JDialog, OWLOntology> entry : new HashMap<>(reportDialogs).entrySet()) {
                if (entry.getValue() != activeOntology) {
                    parent = entry.getKey().getOwner();
                    entry.getKey().dispose();
                    reportDialogs.remove(entry.getKey());
                    closedReport = true;
                }
            }
            if (!closedReport || disposed || restartPromptOpen) {
                return;
            }
            restartPromptOpen = true;
            if (checkWorker != null) {
                checkWorker.cancel(false);
            }
            boolean canRestart = hasCheckableOntology();
            updateEnabledState();
            try {
                restartRequested = showRestartInformation(parent, canRestart) && canRestart && !disposed;
            } finally {
                restartPromptOpen = false;
                updateEnabledState();
            }
            restartCheckIfReady();
        };
        if (SwingUtilities.isEventDispatchThread()) {
            closeReports.run();
        } else {
            SwingUtilities.invokeLater(closeReports);
        }
    }

    boolean showRestartInformation(Component parent, boolean canRestart) {
        String message = canRestart
                ? "The active ontology has changed. Click OK to rerun the declaration check "
                    + "and reopen the report for the current ontology."
                : "The active ontology has changed. There is no active ontology with axioms to check. "
                    + "Open or select an ontology, then run Check entity declarations again.";
        return JOptionPane.showOptionDialog(parent, message, DeclarationCheckReportPanel.TITLE,
                JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, new Object[]{"OK"}, "OK") == 0;
    }

    private void restartCheckIfReady() {
        if (restartRequested && !restartPromptOpen && checkWorker == null && !disposed) {
            restartRequested = false;
            actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "restart"));
        }
    }

    private void requestEnabledUpdate() {
        if (SwingUtilities.isEventDispatchThread()) {
            updateEnabledState();
        } else {
            SwingUtilities.invokeLater(this::updateEnabledState);
        }
    }

    private void updateEnabledState() {
        setEnabled(!disposed && !restartPromptOpen && checkWorker == null && hasCheckableOntology());
    }

    @Override
    public void initialise() throws Exception {
        getOWLModelManager().addListener(modelListener);
        getOWLModelManager().addOntologyChangeListener(contentListener);
        updateEnabledState();
    }

    @Override
    public void dispose() {
        disposed = true;
        restartRequested = false;
        getOWLModelManager().removeListener(modelListener);
        getOWLModelManager().removeOntologyChangeListener(contentListener);
        setEnabled(false);
        if (checkWorker != null) {
            checkWorker.cancel(false);
        }
        Runnable closeReports = () -> {
            for (JDialog report : new ArrayList<>(reportDialogs.keySet())) {
                report.dispose();
            }
            reportDialogs.clear();
        };
        if (SwingUtilities.isEventDispatchThread()) {
            closeReports.run();
        } else {
            SwingUtilities.invokeLater(closeReports);
        }
    }
}
