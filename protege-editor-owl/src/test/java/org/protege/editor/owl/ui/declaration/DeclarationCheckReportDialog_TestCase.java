package org.protege.editor.owl.ui.declaration;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.OWLWorkspace;
import org.protege.editor.owl.model.selection.OWLSelectionModel;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.semanticweb.owlapi.model.OWLOntology;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntologyChangeListener;
import org.semanticweb.owlapi.model.OWLOntologyManager;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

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
            assertTrue(findButton(panel, "Refresh").isEnabled());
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
            table.getRowSorter().toggleSortOrder(3);
            table.getRowSorter().toggleSortOrder(3);
            OWLEntity target = ((DeclarationCheckTableModel) table.getModel()).row(
                    table.convertRowIndexToModel(0)).entity;
            java.awt.Rectangle cell = table.getCellRect(0, 1, false);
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
    public void shouldDisposeTheReportAndControllerWhenOKIsChosen() throws Exception {
        SwingUtilities.invokeAndWait(() -> ((JOptionPane) dialog.getContentPane()).setValue(JOptionPane.OK_OPTION));
        assertClosedAndCleanedUp();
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
            assertFalse(findButton(panel, "Refresh").isEnabled());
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
