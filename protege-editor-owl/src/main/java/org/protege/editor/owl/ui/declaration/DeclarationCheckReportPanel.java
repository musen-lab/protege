package org.protege.editor.owl.ui.declaration;

import org.protege.editor.core.ui.util.ComponentFactory;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.OWLWorkspace;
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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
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
    private DeclarationCheckboxGestures checkboxGestures;
    private boolean synchronizingChecks;
    private boolean sortingRows;

    private DeclarationCheckReportPanel(OWLEditorKit owlEditorKit,
                                        DeclarationCheckTableModel.ReportData report) {
        this(DeclarationDestinationPanel.entityRenderer(checkNotNull(owlEditorKit)),
                entity -> owlEditorKit.getOWLModelManager().getDisabmiguatedRendering(entity, UNESCAPED_RENDERING),
                report);
        installEntityNavigation(owlEditorKit.getOWLWorkspace());
        OWLOntology root = owlEditorKit.getOWLModelManager().getActiveOntology();
        installResolutionActions(owlEditorKit.getOWLModelManager(), root,
                new DeclarationResolutionDialogs(this, DeclarationDestinationPanel.entityRenderer(owlEditorKit)));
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
                if (checkboxGestures != null) {
                    checkboxGestures.stopDragging();
                }
                sortingRows = true;
                try {
                    super.sorterChanged(event);
                } finally {
                    sortingRows = false;
                }
                if (table != null && model.getCheckedRowCount() > 0) {
                    synchronizeCheckedSelection();
                }
                updateDetails();
            }

            @Override
            public void changeSelection(int row, int column, boolean toggle, boolean extend) {
                if (!synchronizingChecks && !sortingRows && checkboxGestures != null
                        && column >= 0 && convertColumnIndexToModel(column) != DeclarationCheckTableModel.CHECKED) {
                    checkboxGestures.reset();
                }
                if (!synchronizingChecks && !sortingRows && model.getCheckedRowCount() > 0) {
                    if (column >= 0 && convertColumnIndexToModel(column) == DeclarationCheckTableModel.CHECKED) {
                        return;
                    }
                    model.setAllChecked(false);
                }
                super.changeSelection(row, column, false, false);
            }

            @Override
            protected void processMouseEvent(MouseEvent event) {
                if (checkboxGestures != null && checkboxGestures.mouseEvent(event)) {
                    event.consume();
                    return;
                }
                super.processMouseEvent(event);
            }

            @Override
            protected void processMouseMotionEvent(MouseEvent event) {
                if (checkboxGestures != null && checkboxGestures.mouseMotionEvent(event)) {
                    event.consume();
                    return;
                }
                super.processMouseMotionEvent(event);
            }

            @Override
            public String getToolTipText(MouseEvent event) {
                int viewRow = rowAtPoint(event.getPoint());
                int viewColumn = columnAtPoint(event.getPoint());
                if (viewRow < 0 || viewColumn < 0) {
                    return null;
                }
                int column = convertColumnIndexToModel(viewColumn);
                if (column != DeclarationCheckTableModel.ENTITY && column != DeclarationCheckTableModel.ACTION) {
                    return null;
                }
                DeclarationCheckTableModel.Row row = DeclarationCheckReportPanel.this.model.row(
                        convertRowIndexToModel(viewRow));
                return column == DeclarationCheckTableModel.ENTITY ? row.entityIri : row.detail;
            }
        };
        checkboxGestures = new DeclarationCheckboxGestures(table, model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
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
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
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
                if (column == DeclarationCheckTableModel.ENTITY) {
                    return "Sort by full entity IRI, then entity type (not by displayed label).";
                }
                return column == DeclarationCheckTableModel.ACTION ? "Sort Add or Move suggestions." : null;
            }
        });
        int[] widths = {36, 95, 220, 65, 400};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.getColumnModel().getColumn(DeclarationCheckTableModel.CHECKED).setMinWidth(28);
        table.getColumnModel().getColumn(DeclarationCheckTableModel.CHECKED).setMaxWidth(40);
        JCheckBox checkAll = new JCheckBox();
        checkAll.setHorizontalAlignment(SwingConstants.CENTER);
        checkAll.setOpaque(false);
        checkAll.setContentAreaFilled(false);
        checkAll.setBorderPainted(false);
        checkAll.getAccessibleContext().setAccessibleName("Check all declaration issues");
        CellRendererPane headerPainter = new CellRendererPane();
        JPanel checkHeader = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics graphics) {
                Component background = table.getTableHeader().getDefaultRenderer().getTableCellRendererComponent(
                        table, "", false, false, -1,
                        table.convertColumnIndexToView(DeclarationCheckTableModel.CHECKED));
                headerPainter.paintComponent(graphics, background, this, 0, 0, getWidth(), getHeight(), true);
            }
        };
        // Native header renderers use their parent's color/opacity to preserve themed painting.
        checkHeader.setOpaque(true);
        checkHeader.add(checkAll, BorderLayout.CENTER);
        checkHeader.add(headerPainter, BorderLayout.SOUTH);
        checkHeader.getAccessibleContext().setAccessibleName("Check all declaration issues");
        table.getColumnModel().getColumn(DeclarationCheckTableModel.CHECKED).setHeaderRenderer(
                (view, value, selected, focused, row, column) -> {
                    boolean all = model.getRowCount() > 0 && model.getCheckedRowCount() == model.getRowCount();
                    checkAll.setSelected(all);
                    checkAll.putClientProperty("JButton.selectedState",
                            model.getCheckedRowCount() > 0 && !all ? "indeterminate" : null);
                    checkAll.setEnabled(table.isEnabled() && table.getTableHeader().isEnabled()
                            && model.getRowCount() > 0);
                    checkAll.setBackground(table.getTableHeader().getBackground());
                    checkHeader.setBackground(table.getTableHeader().getBackground());
                    return checkHeader;
                });
        table.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                int column = table.getTableHeader().columnAtPoint(event.getPoint());
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 1
                        && table.isEnabled() && table.getTableHeader().isEnabled() && column >= 0
                        && table.convertColumnIndexToModel(column) == DeclarationCheckTableModel.CHECKED) {
                    if (table.isEditing()) {
                        table.getCellEditor().stopCellEditing();
                    }
                    checkboxGestures.reset();
                    model.setAllChecked(model.getCheckedRowCount() != model.getRowCount());
                }
            }
        });
        model.addTableModelListener(event -> {
            synchronizeCheckedSelection();
            table.getTableHeader().repaint();
        });
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                if (!synchronizingChecks && !sortingRows && model.getCheckedRowCount() > 0
                        && !selectionMatchesChecks()) {
                    synchronizeCheckedSelection();
                }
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

    private boolean selectionMatchesChecks() {
        if (table.getSelectedRowCount() != model.getCheckedRowCount()) {
            return false;
        }
        for (int viewRow : table.getSelectedRows()) {
            if (!model.isChecked(table.convertRowIndexToModel(viewRow))) {
                return false;
            }
        }
        return true;
    }

    /** Checked model rows own multi-selection; an unchecked report uses ordinary single selection. */
    private void synchronizeCheckedSelection() {
        synchronizingChecks = true;
        ListSelectionModel selection = table.getSelectionModel();
        selection.setValueIsAdjusting(true);
        try {
            table.clearSelection();
            table.setSelectionMode(model.getCheckedRowCount() > 0
                    ? ListSelectionModel.MULTIPLE_INTERVAL_SELECTION : ListSelectionModel.SINGLE_SELECTION);
            int start = -1;
            for (int viewRow = 0; viewRow < table.getRowCount(); viewRow++) {
                boolean checked = model.isChecked(table.convertRowIndexToModel(viewRow));
                if (checked && start < 0) {
                    start = viewRow;
                } else if (!checked && start >= 0) {
                    selection.addSelectionInterval(start, viewRow - 1);
                    start = -1;
                }
            }
            if (start >= 0) {
                selection.addSelectionInterval(start, table.getRowCount() - 1);
            }
            if (model.getCheckedRowCount() == 0) {
                selection.setAnchorSelectionIndex(-1);
                selection.setLeadSelectionIndex(-1);
            }
        } finally {
            selection.setValueIsAdjusting(false);
            synchronizingChecks = false;
        }
        updateDetails();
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
                appendDetail(" ontology.", false);
            } else {
                appendDetail("; choose a destination when resolving.", false);
            }
            if (row.selectionMethod.isPresent()) {
                if (row.defaultDestination) {
                    appendDetail("\nNo unique destination was found; suggesting the ", false);
                    appendDetail("current ontology", true);
                    appendDetail(" as the default.", false);
                } else {
                    String method = row.selectionMethod.get();
                    switch (method) {
                        case "IRI prefix":
                            appendDetail("\nThe suggestion was made using ", false);
                            appendDetail("IRI prefix matching", true);
                            appendDetail(" because its IRI matches the entity’s IRI prefix.", false);
                            break;
                        case "OBO ID":
                            appendDetail("\nThe suggestion was made using ", false);
                            appendDetail("OBO ID matching", true);
                            appendDetail(" because the entity’s OBO ID prefix matches the ontology’s short name.", false);
                            break;
                        case "Import closure":
                            appendDetail("\nThe suggestion was made using ", false);
                            appendDetail("import-closure analysis", true);
                            appendDetail(" because it provides the unique first mention of the entity in the import hierarchy.", false);
                            break;
                        default:
                            appendDetail("\nBased on ", false);
                            appendDetail(method, true);
                            appendDetail(".", false);
                    }
                }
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

    /** Shows a precomputed report without blocking interaction with the ontology editor. */
    static JDialog showDialog(OWLEditorKit owlEditorKit, DeclarationCheckTableModel.ReportData report) {
        DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(owlEditorKit, report);
        JDialog dialog = panel.createDialog(owlEditorKit.getWorkspace());
        try {
            dialog.setVisible(true);
            return dialog;
        } catch (RuntimeException ex) {
            dialog.dispose();
            throw ex;
        }
    }

    /** Uses the same selection/display route as search results without dismissing this report. */
    void installEntityNavigation(OWLWorkspace workspace) {
        checkNotNull(workspace);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(event) || !table.isEnabled()) {
                    return;
                }
                int viewRow = table.rowAtPoint(event.getPoint());
                int viewColumn = table.columnAtPoint(event.getPoint());
                if (viewRow < 0 || viewColumn < 0
                        || table.convertColumnIndexToModel(viewColumn) == DeclarationCheckTableModel.CHECKED) {
                    return;
                }
                OWLEntity entity = model.row(table.convertRowIndexToModel(viewRow)).entity;
                workspace.getOWLSelectionModel().setSelectedEntity(entity);
                workspace.displayOWLEntity(entity);
            }
        });
    }

    void installResolutionActions(OWLModelManager manager, OWLOntology root,
                                  DeclarationResolutionActions.Interaction interaction) {
        resolutionActions = new DeclarationResolutionActions(manager, root, table, this::setReport, interaction);
        add(resolutionActions.getToolbar(), BorderLayout.SOUTH);
    }

    /** Owns the report's lifetime independently of the action that opened it. */
    JDialog createDialog(Component parent) {
        Window owner = parent instanceof Window ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        JButton close = new JButton("Close");
        JPanel closeGroup = new JPanel(new FlowLayout(FlowLayout.TRAILING));
        closeGroup.add(close);
        JPanel footer = new JPanel(new BorderLayout());
        if (resolutionActions != null) {
            footer.add(resolutionActions.getToolbar(), BorderLayout.CENTER);
        }
        footer.add(closeGroup, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        JOptionPane pane = new JOptionPane(this, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION,
                null, new Object[0], null);
        JDialog dialog = new JDialog(owner, TITLE, Dialog.ModalityType.MODELESS) {
            @Override
            public void dispose() {
                disposeResolutionActions();
                super.dispose();
            }
        };
        close.addActionListener(event -> dialog.dispose());
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(pane);
        dialog.setResizable(true);
        pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, event -> {
            if (pane.getValue() != JOptionPane.UNINITIALIZED_VALUE) {
                dialog.dispose();
            }
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                disposeResolutionActions();
            }
        });
        dialog.pack();
        dialog.setLocationRelativeTo(parent);
        return dialog;
    }

    private void disposeResolutionActions() {
        if (resolutionActions != null) {
            resolutionActions.dispose();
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
