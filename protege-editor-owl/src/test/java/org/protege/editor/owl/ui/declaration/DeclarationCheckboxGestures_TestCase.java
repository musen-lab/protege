package org.protege.editor.owl.ui.declaration;

import org.junit.Before;
import org.junit.Test;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;
import static org.protege.editor.owl.model.declaration.DeclarationReportFixtures.report;
import static org.protege.editor.owl.ui.declaration.DeclarationCheckTableModel.*;

/** Dispatches complete mouse sequences, including modifiers, before the native editor sees them. */
public class DeclarationCheckboxGestures_TestCase {

    private DeclarationCheckReportPanel panel;
    private JTable table;
    private DeclarationCheckTableModel model;

    @Before
    public void setUp() throws Exception {
        SwingUtilities.invokeAndWait(() -> createPanel(8));
    }

    private void createPanel(int rows) {
        panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(rows, 0, 0))));
        table = findTable(panel);
        model = (DeclarationCheckTableModel) table.getModel();
        table.setSize(1000, Math.max(300, rows * table.getRowHeight()));
        table.getTableHeader().setSize(1000, 24);
    }

    @Test
    public void shouldToggleExactlyOncePerCompleteMouseClick() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            click(2, false);
            assertViews(2);
            assertFalse(table.isEditing());
            click(2, false);
            assertViews();
            assertFalse(table.isEditing());
        });
    }

    @Test
    public void shouldShiftCheckAnInclusiveRangeWithoutClearingOtherChecks() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            click(7, false);
            click(1, false);
            click(5, true);
            assertViews(1, 2, 3, 4, 5, 7);
        });
    }

    @Test
    public void shouldExtendUpwardsEvenWhenTheEndpointIsAlreadyChecked() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            click(2, false);
            click(6, false);
            click(2, true);
            assertViews(2, 3, 4, 5, 6);
        });
    }

    @Test
    public void shouldClearARangeWhenItsAnchorWasUnchecked() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            clickHeader();
            click(6, false);
            click(2, true);
            assertViews(0, 1, 7);
        });
    }

    @Test
    public void shouldTreatShiftWithoutAnAnchorAsOneCheckboxClick() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            click(5, true);
            assertViews(5);
        });
    }

    @Test
    public void shouldDragCheckInterveningRowsAndNotRetoggleOnRevisitingThem() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            press(1, false);
            drag(6);
            drag(3);
            drag(3);
            release(3, false);
            assertViews(1, 2, 3, 4, 5, 6);
            assertFalse(table.isEditing());
        });
    }

    @Test
    public void shouldDragClearUpwardsAndKeepRowsOutsideTheGesture() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            clickHeader();
            press(6, false);
            drag(2);
            release(2, false);
            assertViews(0, 1, 7);
        });
    }

    @Test
    public void shouldUseDisplayedOrderAndKeepTheAnchorEntityAcrossSorting() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            table.getRowSorter().toggleSortOrder(ENTITY);
            int anchor = table.convertRowIndexToModel(0);
            click(0, false);
            table.getRowSorter().toggleSortOrder(ENTITY);
            int anchorView = table.convertRowIndexToView(anchor);
            assertEquals(7, anchorView);
            click(5, true);
            assertViews(5, 6, 7);
            table.getRowSorter().toggleSortOrder(ENTITY);
            clickHeader();
            assertViews(0, 1, 2, 3, 4, 5, 6, 7);
            clickHeader();
            press(1, false);
            drag(4);
            release(4, false);
            assertViews(1, 2, 3, 4);
        });
    }

    @Test
    public void shouldRecognizeAReorderedCheckboxColumnAndDragAcrossTheRowBody() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            table.moveColumn(table.convertColumnIndexToView(CHECKED), 4);
            press(1, false);
            Rectangle body = table.getCellRect(4, table.convertColumnIndexToView(ENTITY), false);
            table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_DRAGGED, 0,
                    MouseEvent.BUTTON1_DOWN_MASK, body.x + 2, body.y + 2, 0, false, MouseEvent.NOBUTTON));
            release(4, false);
            assertViews(1, 2, 3, 4);
        });
    }

    @Test
    public void shouldResetTheAnchorForAHeaderToggleOrOrdinaryRowSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            click(1, false);
            clickHeader();
            clickHeader();
            click(5, true);
            assertViews(5);
            table.changeSelection(2, table.convertColumnIndexToView(ENTITY), false, false);
            assertEquals(0, model.getCheckedRowCount());
            assertEquals(2, table.getSelectedRow());
            click(6, true);
            assertViews(6);
        });
    }

    @Test
    public void shouldCancelAnInProgressGestureAndAnchorWhenTheReportChanges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            press(1, false);
            panel.setReport(DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(8, 0, 0))));
            drag(6);
            release(6, false);
            assertViews();
            click(5, true);
            assertViews(5);
        });
    }

    @Test
    public void shouldStopPaintingWhenDisabledAndIgnoreDisabledCheckboxClicks() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            press(1, false);
            table.setEnabled(false);
            drag(5);
            release(5, false);
            click(4, false);
            assertViews(1);
            table.setEnabled(true);
            click(6, false);
            assertViews(1, 6);
        });
    }

    @Test
    public void shouldBatchThousandsOfRowsInsteadOfNotifyingForEachCheckbox() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            createPanel(5000);
            AtomicInteger updates = new AtomicInteger();
            model.addTableModelListener(event -> updates.incrementAndGet());
            press(0, false);
            drag(4999);
            release(4999, false);
            assertEquals(5000, model.getCheckedRowCount());
            assertEquals(5000, table.getSelectedRowCount());
            assertEquals(2, updates.get());
        });
    }

    @Test
    public void shouldHandleDragAndShiftCheckingWithTheNativeLookAndFeel() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel original = UIManager.getLookAndFeel();
            JDialog dialog = null;
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                createPanel(8);
                dialog = panel.createDialog(panel);
                dialog.setLocation(-10000, -10000);
                dialog.setVisible(true);
                press(1, false);
                drag(4);
                release(4, false);
                assertViews(1, 2, 3, 4);
                click(7, true);
                assertViews(1, 2, 3, 4, 5, 6, 7);
                assertFalse(table.isEditing());
            } catch (Exception ex) {
                throw new AssertionError(ex);
            } finally {
                if (dialog != null) {
                    dialog.dispose();
                }
                try {
                    UIManager.setLookAndFeel(original);
                } catch (UnsupportedLookAndFeelException ex) {
                    throw new AssertionError(ex);
                }
            }
        });
    }

    private void click(int row, boolean shift) {
        press(row, shift);
        release(row, shift);
        mouse(MouseEvent.MOUSE_CLICKED, row, shift, false);
    }

    private void press(int row, boolean shift) {
        mouse(MouseEvent.MOUSE_PRESSED, row, shift, true);
    }

    private void release(int row, boolean shift) {
        mouse(MouseEvent.MOUSE_RELEASED, row, shift, false);
    }

    private void drag(int row) {
        mouse(MouseEvent.MOUSE_DRAGGED, row, false, true);
    }

    private void mouse(int id, int row, boolean shift, boolean down) {
        Rectangle cell = table.getCellRect(row, table.convertColumnIndexToView(CHECKED), false);
        int modifiers = (shift ? MouseEvent.SHIFT_DOWN_MASK : 0) | (down ? MouseEvent.BUTTON1_DOWN_MASK : 0);
        table.dispatchEvent(new MouseEvent(table, id, 0, modifiers,
                cell.x + cell.width / 2, cell.y + cell.height / 2,
                id == MouseEvent.MOUSE_DRAGGED ? 0 : 1, false,
                id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1));
    }

    private void clickHeader() {
        Rectangle cell = table.getTableHeader().getHeaderRect(table.convertColumnIndexToView(CHECKED));
        table.getTableHeader().dispatchEvent(new MouseEvent(table.getTableHeader(), MouseEvent.MOUSE_CLICKED,
                0, 0, cell.x + 2, 10, 1, false, MouseEvent.BUTTON1));
    }

    private void assertViews(int... expected) {
        boolean[] checked = new boolean[table.getRowCount()];
        for (int row : expected) {
            checked[row] = true;
        }
        assertEquals(expected.length, model.getCheckedRowCount());
        assertEquals(expected.length, table.getSelectedRowCount());
        for (int row = 0; row < checked.length; row++) {
            assertEquals("checkbox at displayed row " + row, checked[row],
                    model.isChecked(table.convertRowIndexToModel(row)));
            assertEquals("highlight at displayed row " + row, checked[row], table.isRowSelected(row));
        }
    }

    private static JTable findTable(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JTable) {
                return (JTable) child;
            }
            if (child instanceof Container) {
                JTable result = findTable((Container) child);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }
}
