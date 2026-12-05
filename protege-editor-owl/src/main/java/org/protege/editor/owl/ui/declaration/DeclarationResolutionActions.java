package org.protege.editor.owl.ui.declaration;

import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.declaration.*;
import org.protege.editor.owl.model.declaration.detection.DeclarationChecker;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.protege.editor.owl.model.declaration.resolution.DeclarationResolutionPlanner;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLOntologyID;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;
import org.semanticweb.owlapi.model.OWLOntologyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Coordinates selection, preview, model changes and report refresh; it does not plan repairs. */
final class DeclarationResolutionActions {

    private static final Logger logger = LoggerFactory.getLogger(DeclarationResolutionActions.class);

    /** A per-entity skip differs from closing the dialog and cancelling the batch. */
    static final class DestinationChoice {
        enum Action { USE, SKIP, CANCEL }

        final Action action;
        final OWLOntology target;

        private DestinationChoice(Action action, OWLOntology target) {
            this.action = action;
            this.target = target;
        }

        static DestinationChoice use(OWLOntology target) {
            return new DestinationChoice(Action.USE, java.util.Objects.requireNonNull(target));
        }

        static DestinationChoice skip() {
            return new DestinationChoice(Action.SKIP, null);
        }

        static DestinationChoice cancel() {
            return new DestinationChoice(Action.CANCEL, null);
        }
    }

    interface Interaction {
        DestinationChoice chooseMissingTarget(OWLEntity entity, List<OWLOntology> ontologies,
                                               Optional<OWLOntologyID> suggested, int index, int total);
        DestinationChoice chooseMisplacedTarget(OWLEntity entity, List<OWLOntology> ontologies,
                                                 Optional<OWLOntologyID> suggested, int index, int total);
        boolean confirm(DeclarationResolutionPlanner.Plan plan);
        void showError(String message);
    }

    private final OWLModelManager modelManager;
    private final OWLOntologyManager ontologyManager;
    private final OWLOntology root;
    private final JTable table;
    private final DeclarationCheckTableModel tableModel;
    private final Consumer<DeclarationCheckTableModel.ReportData> display;
    private final Interaction interaction;
    private final JButton selected = new JButton("Resolve selected…");
    private final JButton acceptSelected = new JButton("Accept and resolve selected");
    private final JButton all = new JButton("Resolve all…");
    private final JButton acceptAll = new JButton("Accept and resolve all");
    private final JButton refresh = new JButton("Refresh");
    private final JLabel progress = new JLabel();
    private final JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING));
    private final AtomicLong revision = new AtomicLong();
    private final OWLOntologyChangeListener changeListener = changes -> revision.incrementAndGet();
    private boolean hasFindings;
    private boolean disposed;
    private SwingWorker<?, ?> worker;

    DeclarationResolutionActions(OWLModelManager modelManager, OWLOntology root, JTable table,
                                 Consumer<DeclarationCheckTableModel.ReportData> display, Interaction interaction) {
        this.modelManager = modelManager;
        this.ontologyManager = modelManager.getOWLOntologyManager();
        this.root = root;
        this.table = table;
        this.tableModel = (DeclarationCheckTableModel) table.getModel();
        this.display = display;
        this.interaction = interaction;
        ontologyManager.addOntologyChangeListener(changeListener);
        selected.setToolTipText("Resolve the selected findings; use Ctrl/Command or Shift to select multiple rows.");
        acceptSelected.setToolTipText("Use the selected findings' suggested ontology locations and go straight to the repair preview.");
        all.setToolTipText("Preview repairs for all findings in this report.");
        acceptAll.setToolTipText("Use all suggested ontology locations and go straight to the repair preview.");
        selected.addActionListener(event -> resolve(false, false));
        acceptSelected.addActionListener(event -> resolve(false, true));
        all.addActionListener(event -> resolve(true, false));
        acceptAll.addActionListener(event -> resolve(true, true));
        refresh.addActionListener(event -> refresh());
        toolbar.add(selected);
        toolbar.add(all);
        toolbar.add(acceptSelected);
        toolbar.add(acceptAll);
        toolbar.add(refresh);
        toolbar.add(progress);
        table.getSelectionModel().addListSelectionListener(event -> updateEnabled());
        hasFindings = tableModel.getRowCount() > 0;
        updateEnabled();
    }

    JComponent getToolbar() {
        return toolbar;
    }

    boolean isBusy() {
        return worker != null;
    }

    void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        ontologyManager.removeOntologyChangeListener(changeListener);
        if (worker != null) {
            worker.cancel(false);
        }
        updateEnabled();
    }

    private List<Object> selectFindings(boolean everyRow) {
        List<Object> findings = new ArrayList<>();
        if (everyRow) {
            for (int modelRow = 0; modelRow < tableModel.getRowCount(); modelRow++) {
                findings.add(tableModel.row(modelRow).finding);
            }
        } else {
            for (int viewRow : table.getSelectedRows()) {
                findings.add(tableModel.row(table.convertRowIndexToModel(viewRow)).finding);
            }
        }
        return findings;
    }

    private void updateEnabled() {
        selected.setEnabled(!disposed && !isBusy() && !table.getSelectionModel().isSelectionEmpty());
        acceptSelected.setEnabled(selected.isEnabled());
        all.setEnabled(!disposed && !isBusy() && hasFindings);
        acceptAll.setEnabled(!disposed && !isBusy() && hasFindings);
        refresh.setEnabled(!disposed && !isBusy());
        table.setEnabled(!disposed && !isBusy());
        table.getTableHeader().setEnabled(!disposed && !isBusy());
    }

    private void requireCurrentRoot() {
        if (disposed || modelManager.getActiveOntology() != root
                || !ontologyManager.getOntologies().contains(root)) {
            throw new IllegalStateException("The active ontology has changed or was closed. "
                    + "Close this report and run Check entity declarations again.");
        }
    }

    private void requireRevision(long expected) {
        requireCurrentRoot();
        if (revision.get() != expected) {
            throw new IllegalStateException("The ontologies changed while preparing repairs. Refresh the report and try again.");
        }
    }

    private void resolve(boolean everyRow, boolean acceptSuggestions) {
        if (isBusy() || disposed) {
            return;
        }
        try {
            requireCurrentRoot();
            List<MissingDeclarationFinding> missing = new ArrayList<>();
            List<MisplacedDeclarationFinding> misplaced = new ArrayList<>();
            for (Object finding : selectFindings(everyRow)) {
                if (finding instanceof MissingDeclarationFinding) {
                    missing.add((MissingDeclarationFinding) finding);
                } else if (finding instanceof MisplacedDeclarationFinding) {
                    misplaced.add((MisplacedDeclarationFinding) finding);
                }
            }
            if (missing.isEmpty() && misplaced.isEmpty()) {
                return;
            }
            Set<OWLOntology> editable = new HashSet<>();
            root.getImportsClosure().stream().filter(modelManager::isMutable).forEach(editable::add);
            long expected = revision.get();
            if (acceptSuggestions) {
                acceptTargetsAndPlan(missing, misplaced, editable, expected);
            } else {
                chooseTargetsAndPlan(missing, misplaced, editable, expected);
            }
        } catch (RuntimeException ex) {
            reportError(ex, "No repairs were applied.\n");
        }
    }

    /** Accepts only actual editable suggestions; it never guesses or silently skips findings. */
    private void acceptTargetsAndPlan(List<MissingDeclarationFinding> missing,
                                      List<MisplacedDeclarationFinding> misplaced, Set<OWLOntology> editable,
                                      long expected) {
        requireRevision(expected);
        Map<OWLOntologyID, OWLOntology> byId = new HashMap<>();
        editable.forEach(ontology -> byId.put(ontology.getOntologyID(), ontology));
        Map<OWLEntity, OWLOntology> targets = new LinkedHashMap<>();
        for (MissingDeclarationFinding finding : missing) {
            OWLEntity entity = finding.getEntity();
            targets.put(entity, requireSuggestedTarget(entity, finding.getPlacementOntology(), byId));
        }
        for (MisplacedDeclarationFinding finding : misplaced) {
            OWLEntity entity = finding.getEntity();
            targets.put(finding.getEntity(), requireSuggestedTarget(entity, Optional.of(finding.getOwningOntology()), byId));
        }
        preparePlan(missing, misplaced, editable, targets, expected);
    }

    private static OWLOntology requireSuggestedTarget(OWLEntity entity, Optional<OWLOntologyID> suggestion,
                                                      Map<OWLOntologyID, OWLOntology> editable) {
        if (suggestion == null || !suggestion.isPresent()) {
            throw new IllegalStateException("No unique suggested ontology for " + entity.getIRI()
                    + ". Use Resolve selected… or Resolve all… to choose its destination. No repairs were applied.");
        }
        OWLOntology target = editable.get(suggestion.get());
        if (target == null) {
            throw new IllegalStateException("The suggested ontology for " + entity.getIRI()
                    + " is not editable or is no longer in the import closure. "
                    + "Use Resolve selected… or Resolve all… to choose its destination. No repairs were applied.");
        }
        return target;
    }

    private void chooseTargetsAndPlan(List<MissingDeclarationFinding> missing,
                                      List<MisplacedDeclarationFinding> misplaced,
                                      Set<OWLOntology> editable, long expected) {
        requireRevision(expected);
        if (editable.isEmpty()) {
            throw new IllegalStateException("No ontology in this report's import closure is editable.");
        }
        List<OWLOntology> choices = new ArrayList<>(editable);
        choices.sort(Comparator.comparing(ontology -> OntologyIdFormat.format(ontology.getOntologyID())));
        choices = Collections.unmodifiableList(choices);
        Map<OWLEntity, OWLOntology> targets = new LinkedHashMap<>();
        List<MissingDeclarationFinding> chosenMissing = new ArrayList<>();
        List<MisplacedDeclarationFinding> chosenMisplaced = new ArrayList<>();
        int index = 0;
        for (MissingDeclarationFinding finding : missing) {
            OWLEntity entity = finding.getEntity();
            DestinationChoice choice = interaction.chooseMissingTarget(entity, choices, finding.getPlacementOntology(),
                    ++index, missing.size());
            if (choice.action == DestinationChoice.Action.CANCEL) {
                return; // Closing a destination dialog still abandons the batch.
            }
            requireRevision(expected);
            if (choice.action == DestinationChoice.Action.SKIP) {
                continue;
            }
            targets.put(entity, choice.target);
            chosenMissing.add(finding);
        }
        index = 0;
        for (MisplacedDeclarationFinding finding : misplaced) {
            OWLEntity entity = finding.getEntity();
            DestinationChoice choice = interaction.chooseMisplacedTarget(entity, choices,
                    Optional.of(finding.getOwningOntology()), ++index, misplaced.size());
            if (choice.action == DestinationChoice.Action.CANCEL) {
                return;
            }
            requireRevision(expected);
            if (choice.action == DestinationChoice.Action.SKIP) {
                continue;
            }
            targets.put(entity, choice.target);
            chosenMisplaced.add(finding);
        }
        if (!chosenMissing.isEmpty() || !chosenMisplaced.isEmpty()) {
            preparePlan(chosenMissing, chosenMisplaced, editable, targets, expected);
        }
    }

    private void preparePlan(List<MissingDeclarationFinding> missing,
                             List<MisplacedDeclarationFinding> misplaced, Set<OWLOntology> editable,
                             Map<OWLEntity, OWLOntology> targets, long expected) {
        requireRevision(expected);
        DeclarationResolutionPlanner planner = new DeclarationResolutionPlanner(root, editable::contains);
        runInBackground(() -> planner.plan(missing, misplaced, targets),
                plan -> confirmAndApply(plan, expected), "Preparing repairs…");
    }

    private void confirmAndApply(DeclarationResolutionPlanner.Plan plan, long expected) {
        requireRevision(expected);
        if (!interaction.confirm(plan)) {
            return;
        }
        // A revision counter catches changes during the modal preview without another closure scan.
        requireRevision(expected);
        Set<OWLOntology> affected = new HashSet<>();
        plan.getChanges().forEach(change -> affected.add(change.getOntology()));
        for (OWLOntology ontology : affected) {
            if (!modelManager.isMutable(ontology)) {
                throw new IllegalStateException("An affected ontology is no longer editable. Refresh the report.");
            }
        }
        try {
            // Keep application on the EDT: Protege's history and view listeners expect UI edits here.
            modelManager.applyChanges(plan.getChanges());
        } catch (RuntimeException ex) {
            reportError(ex, "Some edits may have been applied. Check the ontology history and refresh the report.\n");
            return;
        }
        refreshReport();
    }

    private void refresh() {
        if (isBusy() || disposed) {
            return;
        }
        try {
            requireCurrentRoot();
            refreshReport();
        } catch (RuntimeException ex) {
            reportError(ex, "Could not refresh the report.\n");
        }
    }

    private void refreshReport() {
        long expected = revision.get();
        runInBackground(() -> DeclarationCheckReportPanel.rows(
                        DeclarationReportOutline.of(DeclarationChecker.forcingAllChecks().check(root))),
                rows -> {
                    requireRevision(expected);
                    display.accept(rows);
                    hasFindings = !rows.rows.isEmpty();
                    table.clearSelection();
                }, "Refreshing report…");
    }

    /** Runs expensive ontology reads off the EDT; callbacks and all Swing operations stay on it. */
    private <T> void runInBackground(Supplier<T> operation, Consumer<T> completed, String message) {
        SwingWorker<T, Void> next = new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() {
                return operation.get();
            }

            @Override
            protected void done() {
                try {
                    if (!disposed && !isCancelled()) {
                        completed.accept(get());
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    reportError(ex, "The operation was interrupted. Refresh the report before retrying.\n");
                } catch (ExecutionException ex) {
                    reportError(ex.getCause(), "Could not prepare or refresh the report. No new repairs were applied.\n");
                } catch (RuntimeException ex) {
                    reportError(ex, "Could not complete the operation. Refresh the report before retrying.\n");
                } finally {
                    if (worker == this) {
                        worker = null;
                        progress.setText("");
                    }
                    updateEnabled();
                }
            }
        };
        worker = next;
        progress.setText(message);
        updateEnabled();
        next.execute();
    }

    private void reportError(Throwable error, String context) {
        if (disposed) {
            return;
        }
        logger.error("Entity declaration resolution failed", error);
        interaction.showError(context + error.getMessage());
    }
}
