package org.protege.editor.owl.ui.declaration;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.OWLWorkspace;
import org.protege.editor.owl.model.selection.OWLSelectionModel;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.protege.editor.owl.model.declaration.detection.DeclarationChecker;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.AxiomType;
import org.semanticweb.owlapi.model.OWLOntologyChange;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.FlowLayout;
import java.awt.image.BufferedImage;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;
import static org.mockito.Mockito.*;
import static org.protege.editor.owl.model.declaration.DeclarationReportFixtures.report;

/** Native-window checks, run separately when a display is available. */
public class DeclarationCheckReportDialog_TestCase {

    private JFrame owner;
    private JDialog dialog;
    private DeclarationCheckReportPanel panel;
    private OWLOntologyManager manager;
    private OWLOntologyChangeListener listener;
    private OWLWorkspace workspace;
    private OWLSelectionModel selection;

    @Before
    public void setUp() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            owner = new JFrame("Declaration report owner");
            owner.setBounds(-10000, -10000, 400, 300);
            manager = mock(OWLOntologyManager.class);
            OWLOntology root = mock(OWLOntology.class);
            when(manager.getOntologies()).thenReturn(Collections.singleton(root));
            OWLModelManager model = mock(OWLModelManager.class);
            when(model.getOWLOntologyManager()).thenReturn(manager);
            when(model.getActiveOntology()).thenReturn(root);
            panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                    DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(1, 0, 1))));
            panel.installResolutionActions(model, root, mock(DeclarationResolutionActions.Interaction.class));
            workspace = mock(OWLWorkspace.class);
            selection = mock(OWLSelectionModel.class);
            when(workspace.getOWLSelectionModel()).thenReturn(selection);
            panel.installEntityNavigation(workspace);
            dialog = panel.createDialog(owner);
            dialog.setLocation(-10000, -10000);
        });
        ArgumentCaptor<OWLOntologyChangeListener> added = ArgumentCaptor.forClass(OWLOntologyChangeListener.class);
        verify(manager).addOntologyChangeListener(added.capture());
        listener = added.getValue();
    }

    @After
    public void dispose() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            if (dialog != null) {
                dialog.dispose();
            }
            if (owner != null) {
                owner.dispose();
            }
        });
    }

    @Test(timeout = 10000)
    public void shouldKeepTheModelessReportOpenAfterShowingItReturns() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(Dialog.ModalityType.MODELESS, dialog.getModalityType());
            assertFalse(dialog.isModal());
            assertTrue(dialog.isResizable());
            dialog.setVisible(true);
            assertTrue(dialog.isShowing());
            assertTrue(findButton(panel, "Rerun check").isEnabled());
            AtomicInteger edits = new AtomicInteger();
            JButton editorAction = new JButton("Editor action");
            editorAction.addActionListener(event -> edits.incrementAndGet());
            owner.add(editorAction);
            editorAction.doClick();
            assertEquals(1, edits.get());
            verify(manager, never()).removeOntologyChangeListener(listener);
        });
    }

    @Test
    public void shouldNavigateOnDoubleClickWithoutClosingTheResultsWindow() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            dialog.setVisible(true);
            JTable table = findTable(panel);
            table.getRowSorter().toggleSortOrder(DeclarationCheckTableModel.DESTINATION);
            table.getRowSorter().toggleSortOrder(DeclarationCheckTableModel.DESTINATION);
            OWLEntity target = ((DeclarationCheckTableModel) table.getModel()).row(
                    table.convertRowIndexToModel(0)).entity;
            java.awt.Rectangle cell = table.getCellRect(0, DeclarationCheckTableModel.ENTITY, false);
            table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0,
                    cell.x + 1, cell.y + 1, 2, false, MouseEvent.BUTTON1));
            verify(selection).setSelectedEntity(target);
            verify(workspace).displayOWLEntity(target);
            assertTrue(dialog.isDisplayable());
            assertTrue(dialog.isShowing());
            assertSame(dialog, SwingUtilities.getWindowAncestor(table));
            verify(manager, never()).removeOntologyChangeListener(listener);
        });
    }

    @Test
    public void shouldSelectMultipleRowsByNativeDragging() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            dialog.setVisible(true);
            JTable table = findTable(panel);
            dragBetweenRows(table);
            assertEquals(2, table.getSelectedRowCount());
            assertTrue(findButton(panel, "Apply suggested fixes…").isEnabled());
            assertTrue(findButton(panel, "Manually fix…").isEnabled());
            assertTrue(dialog.isShowing());
        });
    }

    @Test(timeout = 15000)
    public void shouldSelectRowsAfterCancellingSelectedRepairs() throws Exception {
        assertSelectionAfterAbandoningResolution("Apply suggested fixes…", "Cancel");
    }

    @Test(timeout = 15000)
    public void shouldSelectRowsAfterSkippingSelectedDestinations() throws Exception {
        assertSelectionAfterAbandoningResolution("Manually fix…", "Skip");
    }

    private void assertSelectionAfterAbandoningResolution(String action, String dismiss) throws Exception {
        OWLOntology root = prepareRealRepairReport();
        CountDownLatch dismissed = new CountDownLatch(dismiss.equals("Skip") ? 3 : 1);
        Timer dismissDialogs = new Timer(25, event -> {
            for (Window child : dialog.getOwnedWindows()) {
                if (child.isShowing()) {
                    JButton button = findButton(child, dismiss);
                    if (dismiss.equals("Skip") && dismissed.getCount() == 1 && child instanceof JDialog) {
                        JOptionPane information = findOptionPane(child);
                        assertNotNull(information);
                        assertEquals(JOptionPane.INFORMATION_MESSAGE, information.getMessageType());
                        assertEquals("All selected issues were skipped. No changes were made.", information.getMessage());
                        button = findButton(child, "OK");
                    }
                    if (button != null) {
                        button.doClick();
                        dismissed.countDown();
                        if (dismissed.getCount() == 0) {
                            ((Timer) event.getSource()).stop();
                        }
                        break;
                    }
                }
            }
        });
        try {
            SwingUtilities.invokeAndWait(() -> {
                JTable table = findTable(panel);
                table.setRowSelectionInterval(0, 1);
                assertEquals(2, table.getSelectedRowCount());
                dismissDialogs.start();
                findButton(panel, action).doClick();
            });
            assertTrue("Resolution dialog was not dismissed", dismissed.await(5, TimeUnit.SECONDS));
            AtomicBoolean enabled = new AtomicBoolean();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            do {
                SwingUtilities.invokeAndWait(() -> enabled.set(findTable(panel).isEnabled()));
                if (enabled.get()) {
                    break;
                }
                Thread.sleep(10);
            } while (System.nanoTime() < deadline);
            assertTrue("Table remained disabled after dismissal", enabled.get());
            SwingUtilities.invokeAndWait(() -> {
                JTable table = findTable(panel);
                DeclarationCheckTableModel model = (DeclarationCheckTableModel) table.getModel();
                assertEquals(2, table.getSelectedRowCount());
                assertTrue(root.getAxioms(AxiomType.DECLARATION).isEmpty());
                int view = table.convertRowIndexToView(2);
                java.awt.Rectangle cell = table.getCellRect(view,
                        table.convertColumnIndexToView(DeclarationCheckTableModel.ENTITY), false);
                table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_PRESSED, 0, MouseEvent.BUTTON1_DOWN_MASK,
                        cell.x + 2, cell.y + 2, 1, false, MouseEvent.BUTTON1));
                table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_RELEASED, 0, 0,
                        cell.x + 2, cell.y + 2, 1, false, MouseEvent.BUTTON1));
                table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0,
                        cell.x + 2, cell.y + 2, 1, false, MouseEvent.BUTTON1));
                assertEquals(1, table.getSelectedRowCount());
                assertEquals(2, table.convertRowIndexToModel(table.getSelectedRow()));
                assertTrue(dialog.isShowing());
            });
        } finally {
            dismissDialogs.stop();
        }
    }

    private OWLOntology prepareRealRepairReport() throws Exception {
        OWLOntologyManager actual = OWLManager.createOWLOntologyManager();
        OWLOntology root = actual.createOntology(IRI.create("urn:selection-repro"));
        for (int i = 0; i < 3; i++) {
            actual.addAxiom(root, actual.getOWLDataFactory().getOWLSubClassOfAxiom(
                    actual.getOWLDataFactory().getOWLClass(IRI.create("urn:issue" + i)),
                    actual.getOWLDataFactory().getOWLThing()));
        }
        OWLModelManager model = mock(OWLModelManager.class);
        when(model.getOWLOntologyManager()).thenReturn(actual);
        when(model.getActiveOntology()).thenReturn(root);
        when(model.isMutable(any())).thenReturn(true);
        doAnswer(call -> {
            java.util.List<OWLOntologyChange> changes = call.getArgument(0);
            actual.applyChanges(changes);
            return null;
        }).when(model).applyChanges(anyList());
        DeclarationCheckTableModel.ReportData data = DeclarationCheckReportPanel.rows(
                DeclarationReportOutline.of(DeclarationChecker.forcingAllChecks().check(root)));
        SwingUtilities.invokeAndWait(() -> {
            dialog.dispose();
            DefaultListCellRenderer renderer = new DefaultListCellRenderer();
            panel = new DeclarationCheckReportPanel(renderer, data);
            panel.installResolutionActions(model, root, new DeclarationResolutionDialogs(panel, renderer));
            dialog = panel.createDialog(owner);
            dialog.setLocation(-10000, -10000);
            dialog.setVisible(true);
            assertEquals(3, findTable(panel).getRowCount());
        });
        return root;
    }

    private static void dragBetweenRows(JTable table) {
        java.awt.Rectangle first = table.getCellRect(0, table.convertColumnIndexToView(DeclarationCheckTableModel.ENTITY), false);
        java.awt.Rectangle second = table.getCellRect(1, table.convertColumnIndexToView(DeclarationCheckTableModel.ENTITY), false);
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_PRESSED, 0, MouseEvent.BUTTON1_DOWN_MASK,
                first.x + 2, first.y + 2, 1, false, MouseEvent.BUTTON1));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_DRAGGED, 0, MouseEvent.BUTTON1_DOWN_MASK,
                second.x + 2, second.y + 2, 0, false, MouseEvent.NOBUTTON));
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_RELEASED, 0, 0,
                second.x + 2, second.y + 2, 1, false, MouseEvent.BUTTON1));
    }

    @Test
    public void shouldCloseOnEscapeWithoutAnExtraOKButton() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JOptionPane pane = (JOptionPane) dialog.getContentPane();
            assertEquals(0, pane.getOptions().length);
            assertNull(findButton(pane, "OK"));
            assertNotNull(findButton(pane, "Apply suggested fixes…"));
            assertNotNull(findButton(pane, "Manually fix…"));
            assertNotNull(findButton(pane, "Rerun check"));
            Object key = pane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(
                    KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
            assertNotNull(key);
            Action close = pane.getActionMap().get(key);
            assertNotNull(close);
            close.actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, "escape"));
        });
        assertClosedAndCleanedUp();
    }

    @Test
    public void shouldShowARightAlignedCloseButtonAndCleanUpWhenItIsPressed() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            dialog.setVisible(true);
            JButton close = findButton(dialog.getContentPane(), "Close");
            assertNotNull(close);
            Container closeGroup = close.getParent();
            Container footer = closeGroup.getParent();
            FlowLayout layout = (FlowLayout) closeGroup.getLayout();
            java.awt.Rectangle closeBounds = SwingUtilities.convertRectangle(closeGroup, close.getBounds(), footer);
            assertEquals(footer.getWidth() - footer.getInsets().right - layout.getHgap(),
                    closeBounds.x + closeBounds.width);
            assertTrue(closeBounds.x > footer.getWidth() / 2);
            for (String text : new String[]{"Apply suggested fixes…", "Manually fix…", "Rerun check"}) {
                JButton action = findButton(panel, text);
                java.awt.Rectangle bounds = SwingUtilities.convertRectangle(action.getParent(), action.getBounds(), footer);
                assertEquals("Button on a different row: " + text, closeBounds.y, bounds.y);
                assertTrue(bounds.x + bounds.width < closeBounds.x);
            }
            close.doClick();
        });
        assertClosedAndCleanedUp();
    }

    @Test
    public void shouldKeepAllActionsAndCloseVisibleWithNormalAndLargeFonts() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            dialog.setVisible(true);
            for (float size : new float[]{12f, 24f}) {
                for (String text : new String[]{"Apply suggested fixes…", "Manually fix…",
                        "Rerun check", "Close"}) {
                    JButton button = findButton(panel, text);
                    button.setFont(button.getFont().deriveFont(size));
                }
                dialog.pack();
                dialog.validate();
                JButton close = findButton(panel, "Close");
                Container footer = close.getParent().getParent();
                java.awt.Rectangle closeBounds = SwingUtilities.convertRectangle(close.getParent(), close.getBounds(), footer);
                for (String text : new String[]{"Apply suggested fixes…", "Manually fix…",
                        "Rerun check"}) {
                    JButton button = findButton(panel, text);
                    java.awt.Rectangle bounds = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), footer);
                    assertEquals(text, closeBounds.y, bounds.y);
                    assertTrue(text, bounds.x + bounds.width <= closeBounds.x);
                    assertTrue(text, bounds.height >= button.getPreferredSize().height);
                    assertTrue(text, bounds.y + bounds.height <= footer.getHeight());
                }
                assertEquals(500, panel.getPreferredSize().height);
                assertTrue(dialog.isResizable());
            }
        });
    }

    @Test
    public void shouldRetainNativeHeaderBackgroundUnderTheSystemLookAndFeel() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            LookAndFeel original = UIManager.getLookAndFeel();
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                DeclarationCheckReportPanel styled = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                        DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(1, 0, 1))));
                JTable table = findTable(styled);
                table.setSize(1000, 300);
                table.doLayout();
                table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
                // Compare equal-sized native cells: Aqua bevel shading varies slightly with width.
                table.getColumnModel().getColumn(DeclarationCheckTableModel.ACTION).setWidth(
                        table.getColumnModel().getColumn(DeclarationCheckTableModel.ISSUE).getWidth());
                table.getColumnModel().getColumn(DeclarationCheckTableModel.ISSUE).setHeaderValue("");
                table.getColumnModel().getColumn(DeclarationCheckTableModel.ACTION).setHeaderValue("");
                for (int column = 0; column < table.getColumnCount(); column++) {
                    assertNull(table.getColumnModel().getColumn(column).getHeaderRenderer());
                }
                table.getTableHeader().setSize(1000, 28);
                BufferedImage image = new BufferedImage(1000, 28, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = image.createGraphics();
                try {
                    table.getTableHeader().paint(graphics);
                } finally {
                    graphics.dispose();
                }
                int normal = table.getTableHeader().getHeaderRect(DeclarationCheckTableModel.ACTION).x + 5;
                for (int y = 6; y < 22; y++) {
                    assertEquals("Header background at y=" + y, image.getRGB(normal, y), image.getRGB(5, y));
                }
            } catch (Exception ex) {
                throw new AssertionError(ex);
            } finally {
                try {
                    UIManager.setLookAndFeel(original);
                } catch (UnsupportedLookAndFeelException ex) {
                    throw new AssertionError(ex);
                }
            }
        });
    }

    @Test
    public void shouldDisposeTheReportAndControllerOnWindowClose() throws Exception {
        SwingUtilities.invokeAndWait(() -> dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING)));
        assertClosedAndCleanedUp();
    }

    @Test
    public void shouldCleanUpTheControllerWhenTheOwnerIsDisposed() throws Exception {
        SwingUtilities.invokeAndWait(owner::dispose);
        assertClosedAndCleanedUp();
    }

    private void assertClosedAndCleanedUp() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(dialog.isDisplayable());
            assertFalse(findButton(panel, "Rerun check").isEnabled());
            dialog.dispose();
        });
        verify(manager, times(1)).removeOntologyChangeListener(listener);
    }

    private static JTable findTable(Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JTable) {
                return (JTable) component;
            }
            if (component instanceof Container) {
                JTable found = findTable((Container) component);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JOptionPane findOptionPane(Component component) {
        if (component instanceof JOptionPane) {
            return (JOptionPane) component;
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                JOptionPane found = findOptionPane(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JButton findButton(Component component, String text) {
        if (component instanceof JButton && ((JButton) component).getText().equals(text)) {
            return (JButton) component;
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                JButton found = findButton(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
