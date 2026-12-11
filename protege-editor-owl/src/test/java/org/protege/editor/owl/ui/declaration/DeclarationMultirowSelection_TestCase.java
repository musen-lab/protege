package org.protege.editor.owl.ui.declaration;

import org.junit.Test;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;
import static org.protege.editor.owl.model.declaration.DeclarationReportFixtures.report;

/** Native table gestures replace the former checkbox state machine. */
public class DeclarationMultirowSelection_TestCase {

    @Test
    public void shouldUseOnlyNativeSelectionAndReadOnlyFindingColumns() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTable table = table(new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                    DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(4, 0, 1)))));
            assertEquals(5, table.getColumnCount());
            assertEquals(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION, table.getSelectionModel().getSelectionMode());
            for (int column = 0; column < table.getColumnCount(); column++) {
                assertFalse(table.isCellEditable(0, column));
                assertNotEquals(Boolean.class, table.getColumnClass(column));
                assertNull(table.getColumnModel().getColumn(column).getHeaderRenderer());
            }
            table.changeSelection(0, 0, false, false);
            table.changeSelection(2, 0, true, false);
            assertArrayEquals(new int[]{0, 2}, table.getSelectedRows());
            table.changeSelection(4, 0, false, true);
            assertArrayEquals(new int[]{2, 3, 4}, table.getSelectedRows());
            for (String key : new String[]{"ctrl A", "meta A"}) {
                table.clearSelection();
                Object binding = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                        .get(KeyStroke.getKeyStroke(key));
                assertEquals("selectAll", binding);
                table.getActionMap().get(binding).actionPerformed(
                        new java.awt.event.ActionEvent(table, 0, key));
                assertEquals(5, table.getSelectedRowCount());
                table.changeSelection(1, 0, false, false);
                assertArrayEquals(new int[]{1}, table.getSelectedRows());
            }
            table.clearSelection();
            assertEquals(0, table.getSelectedRowCount());
        });
    }

    @Test(timeout = 30000)
    public void shouldSupportRealPlatformMouseKeyboardAndDragGestures() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicReference<JFrame> frame = new AtomicReference<>();
        AtomicReference<JTable> table = new AtomicReference<>();
        LookAndFeel originalLookAndFeel = UIManager.getLookAndFeel();
        Robot robot = new Robot();
        robot.setAutoDelay(45);
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                } catch (Exception ex) {
                    throw new AssertionError(ex);
                }
                DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                        DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(4, 0, 1))));
                JFrame window = new JFrame("Multirow gesture regression");
                frame.set(window);
                window.setContentPane(panel);
                window.pack();
                window.setLocationRelativeTo(null);
                window.setVisible(true);
                window.toFront();
                table.set(table(panel));
            });
            robot.waitForIdle();
            Point[] points = new Point[5];
            SwingUtilities.invokeAndWait(() -> {
                JTable view = table.get();
                Point origin = view.getLocationOnScreen();
                for (int row = 0; row < points.length; row++) {
                    Rectangle cell = view.getCellRect(row, DeclarationCheckTableModel.ENTITY, true);
                    points[row] = new Point(origin.x + cell.x + cell.width / 2,
                            origin.y + cell.y + cell.height / 2);
                }
            });
            int menu = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() == InputEvent.META_DOWN_MASK
                    ? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
            click(robot, points[0]);
            robot.waitForIdle();
            assertRows(table.get(), 0); // Let native activation/selection settle before modifier gestures.
            robot.keyPress(menu);
            click(robot, points[2]);
            robot.keyRelease(menu);
            robot.waitForIdle();
            assertRows(table.get(), 0, 2);
            robot.keyPress(menu);
            click(robot, points[0]);
            robot.keyRelease(menu);
            robot.waitForIdle();
            assertRows(table.get(), 2);
            click(robot, points[0]);
            robot.keyPress(KeyEvent.VK_SHIFT);
            click(robot, points[3]);
            robot.keyRelease(KeyEvent.VK_SHIFT);
            robot.waitForIdle();
            assertRows(table.get(), 0, 1, 2, 3);
            click(robot, points[1]);
            robot.keyPress(KeyEvent.VK_SHIFT);
            robot.keyPress(KeyEvent.VK_DOWN);
            robot.keyRelease(KeyEvent.VK_DOWN);
            robot.keyRelease(KeyEvent.VK_SHIFT);
            robot.waitForIdle();
            assertRows(table.get(), 1, 2);
            for (int shortcut : new int[]{KeyEvent.VK_CONTROL, menu}) {
                robot.keyPress(shortcut);
                robot.keyPress(KeyEvent.VK_A);
                robot.keyRelease(KeyEvent.VK_A);
                robot.keyRelease(shortcut);
                robot.waitForIdle();
                assertRows(table.get(), 0, 1, 2, 3, 4);
                click(robot, points[0]);
                robot.waitForIdle();
                assertRows(table.get(), 0);
            }
            robot.mouseMove(points[1].x, points[1].y);
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
            for (int y = points[1].y; y <= points[4].y; y += 4) {
                robot.mouseMove(points[1].x, y);
            }
            robot.mouseMove(points[4].x, points[4].y);
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
            robot.waitForIdle();
            assertRows(table.get(), 1, 2, 3, 4);
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frame.get() != null) {
                    frame.get().dispose();
                }
                try {
                    UIManager.setLookAndFeel(originalLookAndFeel);
                } catch (UnsupportedLookAndFeelException ex) {
                    throw new AssertionError(ex);
                }
            });
        }
    }

    private static void click(Robot robot, Point point) {
        robot.mouseMove(point.x, point.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
    }

    private static void assertRows(JTable table, int... expected) throws Exception {
        SwingUtilities.invokeAndWait(() -> assertArrayEquals(expected, table.getSelectedRows()));
    }

    private static JTable table(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JTable) {
                return (JTable) child;
            }
            if (child instanceof Container) {
                JTable found = table((Container) child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
