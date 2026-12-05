package org.protege.editor.owl.ui.declaration;

import org.protege.editor.core.ui.util.ComponentFactory;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntology;

import javax.annotation.Nonnull;
import javax.swing.*;
import javax.swing.event.RowSorterEvent;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.function.Function;

import static com.google.common.base.Preconditions.checkNotNull;
import static org.protege.editor.owl.ui.renderer.RenderingEscapeUtils.RenderingEscapeSetting.UNESCAPED_RENDERING;

/** Flat, sortable Tools report with inline issue kinds and read-only selection details. */
public final class DeclarationCheckReportPanel extends JPanel {

    static final String TITLE = "Entity Declaration Check";

    private final DeclarationCheckTableModel model;
    private final Function<OWLEntity, String> entityRendering;
    private final JLabel empty = new JLabel();
    private final JTextPane details = new JTextPane() {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return new Dimension(1, 4 * getFontMetrics(getFont()).getHeight());
        }
    };
    private final JTable table;
    private DeclarationResolutionActions resolutionActions;

    private DeclarationCheckReportPanel(OWLEditorKit owlEditorKit,
                                        DeclarationCheckTableModel.ReportData report) {
        this(DeclarationDestinationPanel.entityRenderer(checkNotNull(owlEditorKit)),
                entity -> owlEditorKit.getOWLModelManager().getDisabmiguatedRendering(entity, UNESCAPED_RENDERING),
                report);
        OWLOntology root = owlEditorKit.getOWLModelManager().getActiveOntology();
        resolutionActions = new DeclarationResolutionActions(
                owlEditorKit.getOWLModelManager(), root, table, this::setReport,
                new DeclarationResolutionDialogs(this, DeclarationDestinationPanel.entityRenderer(owlEditorKit)));
        add(resolutionActions.getToolbar(), BorderLayout.SOUTH);
    }

    DeclarationCheckReportPanel(ListCellRenderer<? super OWLEntity> entityRenderer,
                                DeclarationCheckTableModel.ReportData report) {
        this(entityRenderer, entity -> entity.getIRI().getShortForm(), report);
    }

    /** Checking and sort keys are precomputed; selected names use the current entity rendering. */
    DeclarationCheckReportPanel(ListCellRenderer<? super OWLEntity> entityRenderer,
                                Function<OWLEntity, String> entityRendering,
                                DeclarationCheckTableModel.ReportData report) {
        checkNotNull(entityRenderer);
        this.entityRendering = checkNotNull(entityRendering);
        setLayout(new BorderLayout(3, 3));
        model = new DeclarationCheckTableModel(checkNotNull(report));
        table = new JTable(model) {
            @Override
            public void sorterChanged(RowSorterEvent event) {
                super.sorterChanged(event);
                updateDetails();
            }

            @Override
            public String getToolTipText(MouseEvent event) {
                int viewRow = rowAtPoint(event.getPoint());
                if (viewRow < 0) {
                    return null;
                }
                DeclarationCheckTableModel.Row row = DeclarationCheckReportPanel.this.model.row(
                        convertRowIndexToModel(viewRow));
                return columnAtPoint(event.getPoint()) == convertColumnIndexToView(DeclarationCheckTableModel.ENTITY)
                        ? row.entityIri : row.detail;
            }
        };
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setRowSorter(new DeclarationCheckTableModel.Sorter(model) {
            @Override
            public void toggleSortOrder(int column) {
                if (table.isEnabled()) {
                    super.toggleSortOrder(column);
                }
            }
        });
        table.setUpdateSelectionOnSort(true);
        table.setFillsViewportHeight(true);
        table.setRowHeight(Math.max(24, table.getFontMetrics(table.getFont()).getHeight() + 8));
        table.setDefaultRenderer(OWLEntity.class, new EntityRenderer(entityRenderer));
        table.setToolTipText("");
        table.getAccessibleContext().setAccessibleName("Entity declaration findings");
        table.setTableHeader(new JTableHeader(table.getColumnModel()) {
            @Override
            public String getToolTipText(MouseEvent event) {
                int viewColumn = columnAtPoint(event.getPoint());
                if (viewColumn < 0) {
                    return null;
                }
                int column = table.convertColumnIndexToModel(viewColumn);
                if (column == DeclarationCheckTableModel.ISSUE) {
                    return "Sort by issue type (Missing or Misplaced).";
                }
                if (column == DeclarationCheckTableModel.ENTITY) {
                    return "Sort by full entity IRI, then entity type (not by displayed label).";
                }
                if (column == DeclarationCheckTableModel.DESTINATION) {
                    return "Sort by suggested ontology and version IRI; no unique suggestion stays last.";
                }
                return column == DeclarationCheckTableModel.ACTION ? "Sort Add or Move suggestions." : null;
            }
        });
        int[] widths = {95, 220, 65, 400};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updateDetails();
            }
        });
        add(empty, BorderLayout.NORTH);
        details.setEditable(false);
        details.setFont(table.getFont());
        details.getAccessibleContext().setAccessibleName("Selected declaration issue details");
        JPanel results = new JPanel(new BorderLayout(0, 6));
        results.add(ComponentFactory.createScrollPane(table), BorderLayout.CENTER);
        results.add(ComponentFactory.createScrollPane(details), BorderLayout.SOUTH);
        add(results, BorderLayout.CENTER);
        setReport(report);
    }

    void setReport(DeclarationCheckTableModel.ReportData report) {
        table.clearSelection();
        table.getSelectionModel().setAnchorSelectionIndex(-1);
        table.getSelectionModel().setLeadSelectionIndex(-1);
        model.setReport(report);
        empty.setText(report.emptyMessage);
        empty.setVisible(!report.emptyMessage.isEmpty());
        updateDetails();
    }

    private void updateDetails() {
        // JTable calls sorterChanged during construction, before the table field is assigned.
        if (table == null) {
            return;
        }
        int selectedCount = table.getSelectedRowCount();
        int selectedRow = table.getSelectedRow();
        details.setText("");
        if (selectedCount == 0 || selectedRow < 0 || selectedRow >= table.getRowCount()) {
            appendDetail("Select a finding to see its suggested fix.", false);
        } else if (selectedCount > 1) {
            appendDetail(selectedCount + " issues selected", true);
        } else {
            DeclarationCheckTableModel.Row row = model.row(table.convertRowIndexToModel(selectedRow));
            appendDetail(row.selectionHeading, true);
            appendDetail("\n" + row.selectionInstruction, false);
            appendDetail(entityRendering.apply(row.entity), true);
            if (row.selectionDestination.isPresent()) {
                appendDetail(" to ", false);
                appendDetail(row.selectionDestination.get(), true);
                appendDetail(".", false);
            } else {
                appendDetail("; choose a destination when resolving.", false);
            }
        }
        details.setCaretPosition(0);
    }

    private void appendDetail(String text, boolean bold) {
        SimpleAttributeSet attributes = new SimpleAttributeSet();
        StyleConstants.setBold(attributes, bold);
        try {
            details.getStyledDocument().insertString(details.getDocument().getLength(), text, attributes);
        } catch (BadLocationException e) {
            throw new IllegalStateException("Could not update declaration details", e);
        }
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(Math.max(1000, super.getPreferredSize().width), 500);
    }

    public static void showDialog(@Nonnull OWLEditorKit owlEditorKit,
                                  @Nonnull DeclarationReportOutline outline) {
        showDialog(owlEditorKit, rows(outline));
    }

    /** Shows a precomputed snapshot so checking/formatting do not scan ontologies on the EDT. */
    static void showDialog(OWLEditorKit owlEditorKit, DeclarationCheckTableModel.ReportData report) {
        DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(owlEditorKit, report);
        JOptionPane pane = new JOptionPane(panel, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION);
        JDialog dialog = pane.createDialog(owlEditorKit.getWorkspace(), TITLE);
        dialog.setResizable(true);
        try {
            dialog.setVisible(true);
        } finally {
            if (panel.resolutionActions != null) {
                panel.resolutionActions.dispose();
            }
            dialog.dispose();
        }
    }

    @Nonnull
    static DeclarationCheckTableModel.ReportData rows(@Nonnull DeclarationReportOutline outline) {
        return DeclarationCheckTableModel.ReportData.of(checkNotNull(outline));
    }

    private static final class EntityRenderer extends DefaultTableCellRenderer {
        private final ListCellRenderer<? super OWLEntity> entityRenderer;
        private final JList<OWLEntity> renderingList = new JList<>();

        private EntityRenderer(ListCellRenderer<? super OWLEntity> entityRenderer) {
            this.entityRenderer = entityRenderer;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                        boolean focused, int viewRow, int viewColumn) {
            renderingList.setFont(table.getFont());
            renderingList.setForeground(table.getForeground());
            renderingList.setBackground(table.getBackground());
            renderingList.setSelectionForeground(table.getSelectionForeground());
            renderingList.setSelectionBackground(table.getSelectionBackground());
            Component component = entityRenderer.getListCellRendererComponent(
                    renderingList, (OWLEntity) value, viewRow, selected, focused);
            component.setForeground(selected ? table.getSelectionForeground() : table.getForeground());
            component.setBackground(selected ? table.getSelectionBackground() : table.getBackground());
            if (component instanceof JComponent) {
                ((JComponent) component).setOpaque(true);
            }
            return component;
        }
    }
}
