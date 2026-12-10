package org.protege.editor.owl.ui.declaration;

import org.protege.editor.owl.model.declaration.resolution.DeclarationResolutionPlanner;
import org.protege.editor.owl.ui.declaration.DeclarationResolutionActions.DestinationChoice;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntologyID;
import org.semanticweb.owlapi.model.OWLOntology;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.util.List;
import java.util.Optional;

/** Swing prompts for destination choice and explicit repair confirmation. */
final class DeclarationResolutionDialogs implements DeclarationResolutionActions.Interaction {

    private final Component parent;

    private final ListCellRenderer entityRenderer;

    DeclarationResolutionDialogs(Component parent, ListCellRenderer entityRenderer) {
        this.parent = parent;
        this.entityRenderer = entityRenderer;
    }

    @Override
    public DestinationChoice chooseMissingTarget(OWLEntity entity, List<OWLOntology> ontologies,
                                           Optional<OWLOntologyID> suggested, int index, int total) {
        return chooseTarget("Add the missing declaration for", entity, ontologies, suggested, index, total, "missing");
    }

    @Override
    public DestinationChoice chooseMisplacedTarget(OWLEntity entity, List<OWLOntology> ontologies,
                                             Optional<OWLOntologyID> suggested, int index, int total) {
        return chooseTarget("Move the misplaced declaration for", entity, ontologies, suggested, index, total, "misplaced");
    }

    private DestinationChoice chooseTarget(String instruction, OWLEntity entity, List<OWLOntology> ontologies,
                                            Optional<OWLOntologyID> suggested, int index, int total, String type) {
        DeclarationDestinationPanel choice = new DeclarationDestinationPanel(
                entityRenderer, entity, ontologies, suggested, instruction);
        JOptionPane prompt = destinationPrompt(choice.getComponent());
        JDialog dialog = prompt.createDialog(parent,
                "Choose destination of " + type + " entity (" + index + " of " + total + ")");
        try {
            while (true) {
                prompt.setValue(JOptionPane.UNINITIALIZED_VALUE);
                dialog.setVisible(true);
                if ("Skip".equals(prompt.getValue())) {
                    return DestinationChoice.skip();
                }
                if (!"OK".equals(prompt.getValue())) {
                    return DestinationChoice.cancel();
                }
                if (choice.getSelectedOntology() != null) {
                    return DestinationChoice.use(choice.getSelectedOntology());
                }
                JOptionPane.showMessageDialog(parent, "Choose an ontology for this entity before continuing.",
                        "Choose declaration destination", JOptionPane.INFORMATION_MESSAGE);
            }
        } finally {
            dialog.dispose();
        }
    }

    /** Builds the per-entity destination prompt with an explicit Skip action. */
    static JOptionPane destinationPrompt(Component content) {
        JOptionPane prompt = new JOptionPane(content, JOptionPane.QUESTION_MESSAGE, JOptionPane.DEFAULT_OPTION,
                null, new Object[]{"OK", "Skip"}, "OK");
        prompt.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "ignoreEscape");
        prompt.getActionMap().put("ignoreEscape", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                // Consume Escape so it cannot discard the destination choices collected so far.
            }
        });
        return prompt;
    }

    @Override
    public boolean confirm(DeclarationResolutionPlanner.Plan plan) {
        DeclarationResolutionPreview preview = new DeclarationResolutionPreview(plan, entityRenderer);
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.add(new JLabel("Resolve " + plan.getFindingCount() + " findings with the following changes?"),
                BorderLayout.NORTH);
        content.add(preview.getComponent(), BorderLayout.CENTER);
        content.add(new JLabel("Changes are undoable. Save the affected ontologies to keep them."), BorderLayout.SOUTH);
        return JOptionPane.showConfirmDialog(parent, content, "Resolve entity declarations",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
    }

    @Override
    public void showInformation(String message) {
        JOptionPane.showMessageDialog(parent, message, DeclarationCheckReportPanel.TITLE, JOptionPane.INFORMATION_MESSAGE);
    }

    @Override
    public void showError(String message) {
        JOptionPane.showMessageDialog(parent, message, DeclarationCheckReportPanel.TITLE, JOptionPane.ERROR_MESSAGE);
    }
}
