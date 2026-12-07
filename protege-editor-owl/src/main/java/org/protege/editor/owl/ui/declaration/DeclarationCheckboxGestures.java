package org.protege.editor.owl.ui.declaration;

import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.event.TableModelEvent;
import java.awt.event.MouseEvent;

/** Checkbox painting and anchored ranges in the table's current displayed order. */
final class DeclarationCheckboxGestures {

    private final JTable table;
    private final DeclarationCheckTableModel model;
    private int anchor = -1;
    private int lastDragRow = -1;
    private boolean dragging;
    private boolean checkboxPress;
    private boolean dragValue;

    DeclarationCheckboxGestures(JTable table, DeclarationCheckTableModel model) {
        this.table = table;
        this.model = model;
        model.addTableModelListener(event -> {
            if (event.getColumn() == TableModelEvent.ALL_COLUMNS) {
                reset();
            }
        });
    }

    void reset() {
        anchor = -1;
        stopDragging();
    }

    void stopDragging() {
        dragging = false;
        lastDragRow = -1;
    }

    /** Run before the native table UI, so its editor cannot toggle a painted checkbox again. */
    boolean mouseEvent(MouseEvent event) {
        if (event.getID() == MouseEvent.MOUSE_RELEASED && checkboxPress
                && SwingUtilities.isLeftMouseButton(event)) {
            checkboxPress = false;
            stopDragging();
            return true;
        }
        if (!table.isEnabled() || !SwingUtilities.isLeftMouseButton(event)) {
            return false;
        }
        int viewRow = table.rowAtPoint(event.getPoint());
        int viewColumn = table.columnAtPoint(event.getPoint());
        boolean checkbox = viewRow >= 0 && viewColumn >= 0
                && table.convertColumnIndexToModel(viewColumn) == DeclarationCheckTableModel.CHECKED;
        if (event.getID() == MouseEvent.MOUSE_CLICKED) {
            return checkbox;
        }
        if (event.getID() != MouseEvent.MOUSE_PRESSED) {
            return false;
        }
        if (!checkbox) {
            checkboxPress = false;
            reset();
            return false;
        }
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
        table.requestFocusInWindow();
        int modelRow = table.convertRowIndexToModel(viewRow);
        boolean extend = event.isShiftDown() && anchor >= 0 && anchor < model.getRowCount();
        // Shift uses the anchor's state: extend a checked range, or clear an unchecked range.
        dragValue = extend ? model.isChecked(anchor) : !model.isChecked(modelRow);
        int start = extend ? table.convertRowIndexToView(anchor) : viewRow;
        if (!extend) {
            anchor = modelRow;
        }
        checkboxPress = true;
        setRange(start < 0 ? viewRow : start, viewRow);
        lastDragRow = viewRow;
        dragging = true;
        return true;
    }

    boolean mouseMotionEvent(MouseEvent event) {
        if (event.getID() != MouseEvent.MOUSE_DRAGGED || !checkboxPress) {
            return false;
        }
        if (!dragging || !table.isEnabled()
                || (event.getModifiersEx() & MouseEvent.BUTTON1_DOWN_MASK) == 0) {
            stopDragging();
            return true;
        }
        int row = table.rowAtPoint(event.getPoint());
        if (row >= 0 && row != lastDragRow) {
            // Include intervening rows even when the mouse skips several between events.
            setRange(lastDragRow, row);
            lastDragRow = row;
            table.scrollRectToVisible(table.getCellRect(row,
                    table.convertColumnIndexToView(DeclarationCheckTableModel.CHECKED), true));
        }
        return true;
    }

    private void setRange(int first, int last) {
        int start = Math.min(first, last);
        int end = Math.max(first, last);
        int[] rows = new int[end - start + 1];
        for (int view = start; view <= end; view++) {
            rows[view - start] = table.convertRowIndexToModel(view);
        }
        model.setCheckedRows(rows, dragValue);
    }
}
