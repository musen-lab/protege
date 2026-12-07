package org.protege.editor.owl.ui.declaration;

import org.junit.Before;
import org.junit.Test;
import org.protege.editor.owl.model.OWLWorkspace;
import org.protege.editor.owl.model.selection.OWLSelectionModel;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.semanticweb.owlapi.model.OWLEntity;

import javax.swing.*;
import java.awt.Component;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.protege.editor.owl.model.declaration.DeclarationReportFixtures.report;
import static org.protege.editor.owl.ui.declaration.DeclarationCheckTableModel.*;

/** Executes checkbox editors, header clicks, sorting and the resulting highlighted scope. */
public class DeclarationCheckboxSelection_TestCase {

    private DeclarationCheckReportPanel panel;
    private JTable table;
    private DeclarationCheckTableModel model;

    @Before
    public void setUp() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                    DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(1, 1, 1))));
            table = findTable(panel);
            model = (DeclarationCheckTableModel) table.getModel();
            table.setSize(1000, 300);
            table.getTableHeader().setSize(1000, 24);
        });
    }

    @Test
    public void shouldReplaceCursorHighlightWithExactlyTheCheckedRows() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            int cursor = table.convertRowIndexToView(0);
            table.changeSelection(cursor, ENTITY, false, false);
            assertEquals(0, table.convertRowIndexToModel(table.getSelectedRow()));
            editCheckbox(1);
            assertEquals(1, model.getCheckedRowCount());
            assertEquals(1, table.getSelectedRowCount());
            assertEquals(1, table.convertRowIndexToModel(table.getSelectedRow()));
            assertFalse(table.isRowSelected(table.convertRowIndexToView(0)));
            editCheckbox(2);
            assertEquals(new HashSet<>(Arrays.asList(model.row(1).entity, model.row(2).entity)), highlighted());
            table.changeSelection(cursor, ENTITY, false, false);
            assertEquals(0, model.getCheckedRowCount());
            assertEquals(1, table.getSelectedRowCount());
            assertTrue(table.isRowSelected(cursor));
            editCheckbox(1);
            editCheckbox(2);
            editCheckbox(1);
            assertEquals(1, table.getSelectedRowCount());
            assertEquals(2, table.convertRowIndexToModel(table.getSelectedRow()));
            editCheckbox(2);
            assertEquals(0, model.getCheckedRowCount());
            assertEquals(0, table.getSelectedRowCount());
            table.changeSelection(cursor, ENTITY, false, false);
            assertEquals(1, table.getSelectedRowCount());
        });
    }

    @Test
    public void shouldAllowReturningToCursorSelectionAfterCheckingMultipleRows() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            editCheckbox(1);
            editCheckbox(2);
            assertTrue(table.isEnabled());
            assertEquals(2, model.getCheckedRowCount());
            int cursor = table.convertRowIndexToView(0);
            table.changeSelection(cursor, ENTITY, false, false);
            assertEquals(0, model.getCheckedRowCount());
            assertEquals(1, table.getSelectedRowCount());
            assertEquals(0, table.convertRowIndexToModel(table.getSelectedRow()));
        });
    }

    @Test
    public void shouldCheckAndClearAllFromTheHeaderWithoutChangingSortOrder() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<? extends RowSorter.SortKey> keys = table.getRowSorter().getSortKeys();
            editCheckbox(1);
            assertFalse(headerCheckbox().isSelected());
            assertEquals("indeterminate", headerCheckbox().getClientProperty("JButton.selectedState"));
            clickHeader();
            assertEquals(3, model.getCheckedRowCount());
            assertEquals(3, table.getSelectedRowCount());
            assertTrue(headerCheckbox().isSelected());
            assertEquals(keys, table.getRowSorter().getSortKeys());
            assertFalse(((DeclarationCheckTableModel.Sorter) table.getRowSorter()).isSortable(CHECKED));
            clickHeader();
            assertEquals(0, model.getCheckedRowCount());
            assertEquals(0, table.getSelectedRowCount());
            assertFalse(headerCheckbox().isSelected());
        });
    }

    @Test
    public void shouldKeepChecksAndHighlightsOnTheSameEntitiesAcrossEverySort() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            editCheckbox(0);
            editCheckbox(2);
            Set<OWLEntity> expected = new HashSet<>(Arrays.asList(model.row(0).entity, model.row(2).entity));
            for (int column : new int[]{ISSUE, ENTITY, ACTION, DESTINATION}) {
                for (int direction = 0; direction < 2; direction++) {
                    table.getRowSorter().toggleSortOrder(column);
                    assertEquals(expected, highlighted());
                    assertEquals(2, model.getCheckedRowCount());
                    for (int view = 0; view < table.getRowCount(); view++) {
                        boolean checked = model.isChecked(table.convertRowIndexToModel(view));
                        assertEquals(checked, table.getValueAt(view, table.convertColumnIndexToView(CHECKED)));
                        assertEquals(checked, table.isRowSelected(view));
                    }
                }
            }
        });
    }

    @Test
    public void shouldClearChecksAndHighlightsButPreserveSortForAFreshReport() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            clickHeader();
            table.getRowSorter().toggleSortOrder(DESTINATION);
            List<? extends RowSorter.SortKey> keys = table.getRowSorter().getSortKeys();
            panel.setReport(DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(1, 0, 0))));
            assertEquals(keys, table.getRowSorter().getSortKeys());
            assertEquals(0, model.getCheckedRowCount());
            assertEquals(0, table.getSelectedRowCount());
            assertFalse(headerCheckbox().isSelected());
            panel.setReport(DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(0, 0, 0))));
            assertFalse(headerCheckbox().isEnabled());
            clickHeader();
            assertEquals(0, model.getCheckedRowCount());
        });
    }

    @Test
    public void shouldAllowOnlySingleCursorSelectionWithoutCheckboxes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(Boolean.class, model.getColumnClass(CHECKED));
            assertTrue(model.isCellEditable(0, CHECKED));
            assertFalse(model.isCellEditable(0, ENTITY));
            table.changeSelection(0, ENTITY, false, false);
            table.changeSelection(2, ENTITY, false, true);
            assertEquals(1, table.getSelectedRowCount());
            table.changeSelection(1, ENTITY, true, false);
            assertEquals(1, table.getSelectedRowCount());
            table.setRowSelectionInterval(0, 2);
            assertEquals(1, table.getSelectedRowCount());
            assertEquals(0, model.getCheckedRowCount());
        });
    }

    @Test
    public void shouldNotNavigateWhenTheCheckboxOrItsHeaderIsClicked() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            OWLWorkspace workspace = mock(OWLWorkspace.class);
            OWLSelectionModel selection = mock(OWLSelectionModel.class);
            when(workspace.getOWLSelectionModel()).thenReturn(selection);
            panel.installEntityNavigation(workspace);
            Rectangle cell = table.getCellRect(0, table.convertColumnIndexToView(CHECKED), false);
            table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0,
                    cell.x + 1, cell.y + 1, 2, false, MouseEvent.BUTTON1));
            clickHeader();
            verify(selection, never()).setSelectedEntity(any());
            verify(workspace, never()).displayOWLEntity(any());
        });
    }

    @Test
    public void shouldIgnoreHeaderCheckingWhileTheTableOrHeaderIsDisabled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            table.setEnabled(false);
            clickHeader();
            assertEquals(0, model.getCheckedRowCount());
            table.setEnabled(true);
            table.getTableHeader().setEnabled(false);
            clickHeader();
            assertEquals(0, model.getCheckedRowCount());
        });
    }

    @Test
    public void shouldPaintTheCheckboxHeaderUsingTheDefaultHeaderBackground() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Color background = new Color(37, 61, 89);
            JLabel standard = new JLabel();
            standard.setOpaque(true);
            standard.setBackground(background);
            table.getTableHeader().setDefaultRenderer((view, value, selected, focused, row, column) -> standard);
            Component renderer = table.getColumnModel().getColumn(CHECKED).getHeaderRenderer()
                    .getTableCellRendererComponent(table, null, false, false, -1, CHECKED);
            renderer.setSize(40, 28);
            ((Container) renderer).doLayout();
            BufferedImage image = new BufferedImage(40, 28, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                renderer.paint(graphics);
            } finally {
                graphics.dispose();
            }
            assertEquals(background.getRGB(), image.getRGB(2, 5));
            assertEquals(background.getRGB(), image.getRGB(38, 22));
            assertFalse(headerCheckbox().isOpaque());
        });
    }

    private void editCheckbox(int modelRow) {
        int view = table.convertRowIndexToView(modelRow);
        assertTrue(table.editCellAt(view, table.convertColumnIndexToView(CHECKED)));
        ((JCheckBox) table.getEditorComponent()).doClick();
        assertFalse(table.isEditing());
    }

    private void clickHeader() {
        Rectangle header = table.getTableHeader().getHeaderRect(table.convertColumnIndexToView(CHECKED));
        table.getTableHeader().dispatchEvent(new MouseEvent(table.getTableHeader(), MouseEvent.MOUSE_CLICKED,
                0, 0, header.x + 2, 10, 1, false, MouseEvent.BUTTON1));
    }

    private JCheckBox headerCheckbox() {
        Component renderer = table.getColumnModel().getColumn(table.convertColumnIndexToView(CHECKED))
                .getHeaderRenderer().getTableCellRendererComponent(table, null, false, false, -1, 0);
        return findCheckbox(renderer);
    }

    private static JCheckBox findCheckbox(Component component) {
        if (component instanceof JCheckBox) {
            return (JCheckBox) component;
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                JCheckBox checkbox = findCheckbox(child);
                if (checkbox != null) {
                    return checkbox;
                }
            }
        }
        return null;
    }

    private Set<OWLEntity> highlighted() {
        Set<OWLEntity> result = new HashSet<>();
        for (int view : table.getSelectedRows()) {
            result.add(model.row(table.convertRowIndexToModel(view)).entity);
        }
        return result;
    }

    private static JTable findTable(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JTable) {
                return (JTable) child;
            }
            if (child instanceof Container) {
                JTable found = findTable((Container) child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
