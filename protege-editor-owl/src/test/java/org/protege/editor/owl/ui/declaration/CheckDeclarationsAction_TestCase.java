package org.protege.editor.owl.ui.declaration;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.OWLWorkspace;
import org.protege.editor.owl.model.selection.OWLSelectionModel;
import org.protege.editor.owl.model.declaration.detection.DeclarationChecker;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.protege.editor.owl.model.event.EventType;
import org.protege.editor.owl.model.event.OWLModelManagerChangeEvent;
import org.protege.editor.owl.model.event.OWLModelManagerListener;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;
import static org.mockito.Mockito.*;

public class CheckDeclarationsAction_TestCase {

    private OWLOntologyManager ontologies;
    private OWLModelManager model;
    private final AtomicReference<OWLOntology> active = new AtomicReference<>();
    private CheckDeclarationsAction action;
    private OWLModelManagerListener listener;
    private OWLOntologyChangeListener contentListener;
    private JDialog report;
    private CountDownLatch reportShown;
    private boolean acceptRestart;
    private boolean nativeRestartPrompt;
    private boolean nativeReports;
    private Runnable duringRestart = () -> { };
    private final List<Boolean> restartAvailability = new ArrayList<>();
    private final List<DeclarationCheckTableModel.ReportData> shownReports = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        ontologies = OWLManager.createOWLOntologyManager();
        model = mock(OWLModelManager.class);
        when(model.getActiveOntology()).thenAnswer(call -> active.get());
        when(model.getOntologies()).thenAnswer(call -> ontologies.getOntologies());
        when(model.getOWLOntologyManager()).thenReturn(ontologies);
        report = mock(JDialog.class);
        when(report.isDisplayable()).thenReturn(true);
        action = new CheckDeclarationsAction() {
            @Override
            public OWLModelManager getOWLModelManager() {
                return model;
            }

            @Override
            JDialog showReport(DeclarationCheckTableModel.ReportData data) {
                if (nativeReports) {
                    DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(), data);
                    panel.installResolutionActions(model, active.get(), mock(DeclarationResolutionActions.Interaction.class));
                    report = panel.createDialog(panel);
                    report.setLocation(-10000, -10000);
                    report.setVisible(true);
                }
                shownReports.add(data);
                reportShown.countDown();
                return report;
            }

            @Override
            boolean showRestartInformation(Component parent, boolean canRestart) {
                assertTrue(SwingUtilities.isEventDispatchThread());
                assertFalse(action.isEnabled());
                restartAvailability.add(canRestart);
                duringRestart.run();
                return nativeRestartPrompt ? super.showRestartInformation(parent, canRestart) : acceptRestart;
            }
        };
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.initialise();
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
        ArgumentCaptor<OWLModelManagerListener> captor = ArgumentCaptor.forClass(OWLModelManagerListener.class);
        verify(model).addListener(captor.capture());
        listener = captor.getValue();
        ArgumentCaptor<OWLOntologyChangeListener> contentCaptor = ArgumentCaptor.forClass(OWLOntologyChangeListener.class);
        verify(model).addOntologyChangeListener(contentCaptor.capture());
        contentListener = contentCaptor.getValue();
    }

    @After
    public void dispose() throws Exception {
        SwingUtilities.invokeAndWait(action::dispose);
    }

    @Test
    public void shouldStartDisabledWithoutALoadedOntology() {
        assertFalse(action.isEnabled());
    }

    @Test
    public void shouldEnableWhenAnOntologyIsLoaded() throws Exception {
        active.set(populatedOntology("urn:loaded"));
        fire(EventType.ONTOLOGY_LOADED);
        assertTrue(action.isEnabled());
    }

    @Test
    public void shouldDisableForANewEmptyAnonymousOntology() throws Exception {
        active.set(ontologies.createOntology());
        fire(EventType.ONTOLOGY_CREATED);
        assertFalse(action.isEnabled());
    }

    @Test
    public void shouldDisableWhenTheActiveOntologyIsNoLongerLoadedAndEnableOnReopen() throws Exception {
        OWLOntology ontology = populatedOntology("urn:loaded");
        active.set(ontology);
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        assertTrue(action.isEnabled());
        ontologies.removeOntology(ontology);
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        assertFalse(action.isEnabled());
        active.set(populatedOntology("urn:reopened"));
        fire(EventType.ONTOLOGY_LOADED);
        assertTrue(action.isEnabled());
    }

    @Test
    public void shouldDisableWhenThereIsNoActiveOntologyEvenIfOthersAreLoaded() throws Exception {
        ontologies.createOntology(IRI.create("urn:other"));
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        assertFalse(action.isEnabled());
    }

    @Test
    public void shouldIgnoreProgrammaticInvocationWithoutAnOntology() throws Exception {
        SwingUtilities.invokeAndWait(() -> action.actionPerformed(new ActionEvent(this, 0, "check")));
        assertFalse(action.isEnabled());
        verify(model, never()).getOWLOntologyManager();
    }

    @Test
    public void shouldRemoveTheListenersAndRemainDisabledAfterDisposal() throws Exception {
        active.set(populatedOntology("urn:disposed"));
        fire(EventType.ONTOLOGY_CREATED);
        assertTrue(action.isEnabled());
        SwingUtilities.invokeAndWait(action::dispose);
        verify(model).removeListener(listener);
        verify(model).removeOntologyChangeListener(contentListener);
        fire(EventType.ONTOLOGY_LOADED);
        assertFalse(action.isEnabled());
    }

    @Test
    public void shouldNotReenableDuringCheckingOrAfterTheLastOntologyDisappears() throws Exception {
        OWLOntology ontology = populatedOntology("urn:loaded");
        Set<OWLOntology> closure = ontology.getImportsClosure();
        OWLOntology slowOntology = spy(ontology);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch completion = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return closure;
        }).when(slowOntology).getImportsClosure();
        active.set(slowOntology);
        when(model.getOntologies()).thenReturn(Collections.singleton(slowOntology));
        fire(EventType.ONTOLOGY_LOADED);
        SwingUtilities.invokeAndWait(() -> action.actionPerformed(new ActionEvent(this, 0, "check")));
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            fire(EventType.ONTOLOGY_LOADED);
            assertFalse(action.isEnabled());
            active.set(null);
            when(model.getOntologies()).thenReturn(Collections.emptySet());
            when(model.getActiveOntology()).thenAnswer(call -> {
                completion.countDown();
                return active.get();
            });
            fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        } finally {
            release.countDown();
        }
        assertTrue(completion.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> assertFalse(action.isEnabled()));
    }

    @Test
    public void shouldEnableAfterTheFirstAxiomAndDisableAfterTheLastAxiomIsRemoved() throws Exception {
        OWLOntology ontology = ontologies.createOntology();
        active.set(ontology);
        fire(EventType.ONTOLOGY_CREATED);
        assertFalse(action.isEnabled());
        OWLAxiom declaration = ontologies.getOWLDataFactory().getOWLDeclarationAxiom(
                ontologies.getOWLDataFactory().getOWLClass(IRI.create("urn:entity")));
        fireContent(new AddAxiom(ontology, declaration));
        assertTrue(action.isEnabled());
        fireContent(new RemoveAxiom(ontology, declaration));
        assertFalse(action.isEnabled());
    }

    @Test
    public void shouldSwitchAvailabilityBetweenPopulatedAndEmptyOntologies() throws Exception {
        OWLOntology populated = populatedOntology("urn:populated");
        OWLOntology empty = ontologies.createOntology();
        active.set(populated);
        fire(EventType.ONTOLOGY_LOADED);
        assertTrue(action.isEnabled());
        active.set(empty);
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        assertFalse(action.isEnabled());
        active.set(populated);
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        assertTrue(action.isEnabled());
    }

    @Test
    public void shouldIgnoreProgrammaticInvocationForAnEmptyOntology() throws Exception {
        active.set(ontologies.createOntology());
        fire(EventType.ONTOLOGY_CREATED);
        SwingUtilities.invokeAndWait(() -> action.actionPerformed(new ActionEvent(this, 0, "check")));
        assertFalse(action.isEnabled());
        verify(model, never()).getOWLOntologyManager();
    }

    @Test
    public void shouldUpdateSwingAvailabilityOnTheEdtAfterBackgroundContentChanges() throws Exception {
        OWLOntology ontology = ontologies.createOntology();
        active.set(ontology);
        fire(EventType.ONTOLOGY_CREATED);
        java.util.concurrent.atomic.AtomicBoolean updatedOnEdt = new java.util.concurrent.atomic.AtomicBoolean();
        action.addPropertyChangeListener(event -> {
            if ("enabled".equals(event.getPropertyName()) && Boolean.TRUE.equals(event.getNewValue())) {
                updatedOnEdt.set(SwingUtilities.isEventDispatchThread());
            }
        });
        AddAxiom change = new AddAxiom(ontology, ontologies.getOWLDataFactory().getOWLDeclarationAxiom(
                ontologies.getOWLDataFactory().getOWLClass(IRI.create("urn:entity"))));
        ontologies.applyChange(change);
        contentListener.ontologiesChanged(Collections.singletonList(change));
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(action.isEnabled());
            assertTrue(updatedOnEdt.get());
        });
    }

    @Test
    public void shouldFinishCheckingWhileTheReportRemainsOpen() throws Exception {
        openReport();
        SwingUtilities.invokeAndWait(() -> assertTrue(action.isEnabled()));
        verify(report).addWindowListener(any(WindowListener.class));
        verify(report, never()).dispose();
    }

    @Test
    public void shouldCloseAllOpenReportsWhenTheActionIsDisposed() throws Exception {
        JDialog first = report;
        openReport();
        report = mock(JDialog.class);
        when(report.isDisplayable()).thenReturn(true);
        openReport();
        SwingUtilities.invokeAndWait(action::dispose);
        verify(first).dispose();
        verify(report).dispose();
        assertFalse(action.isEnabled());
    }

    @Test
    public void shouldCloseAllStaleReportsOnceWhenTheActiveOntologyChanges() throws Exception {
        JDialog first = report;
        openReport();
        report = mock(JDialog.class);
        when(report.isDisplayable()).thenReturn(true);
        openReport();
        doAnswer(call -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            return null;
        }).when(report).dispose();
        active.set(populatedOntology("urn:new-active"));
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        assertTrue(action.isEnabled());
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        SwingUtilities.invokeAndWait(action::dispose);
        verify(first, times(1)).dispose();
        verify(report, times(1)).dispose();
        assertEquals(Collections.singletonList(true), restartAvailability);
        assertEquals(2, shownReports.size());
    }

    @Test
    public void shouldCloseReportsWhenThereIsNoLongerAnActiveOntology() throws Exception {
        openReport();
        active.set(null);
        acceptRestart = true;
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        verify(report).dispose();
        assertEquals(Collections.singletonList(false), restartAvailability);
        assertEquals(1, shownReports.size());
        assertFalse(action.isEnabled());
    }

    @Test
    public void shouldKeepReportsForTheSameOntologyAndUnrelatedModelEvents() throws Exception {
        openReport();
        // Annotation visibility changes also emit ACTIVE_ONTOLOGY_CHANGED without switching ontology.
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        fire(EventType.ONTOLOGY_SAVED);
        fire(EventType.ENTITY_RENDERING_CHANGED);
        assertTrue(restartAvailability.isEmpty());
        verify(report, never()).dispose();
        assertTrue(action.isEnabled());
    }

    @Test
    public void shouldCloseStaleReportsOnTheEdtAfterABackgroundOntologyChange() throws Exception {
        openReport();
        doAnswer(call -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            return null;
        }).when(report).dispose();
        active.set(populatedOntology("urn:background-active"));
        listener.handleChange(new OWLModelManagerChangeEvent(model, EventType.ACTIVE_ONTOLOGY_CHANGED));
        SwingUtilities.invokeAndWait(() -> verify(report).dispose());
    }

    @Test
    public void shouldAllowANewReportForTheNewActiveOntologyAfterClosingTheOldReport() throws Exception {
        JDialog first = report;
        openReport();
        active.set(populatedOntology("urn:switched-active"));
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        verify(first).dispose();
        report = mock(JDialog.class);
        when(report.isDisplayable()).thenReturn(true);
        openReport();
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        verify(report, never()).dispose();
        assertTrue(action.isEnabled());
    }

    @Test
    public void shouldRerunAndReopenForTheNewOntologyOnlyAfterAcknowledgement() throws Exception {
        JDialog oldReport = report;
        openReport();
        OWLOntology next = populatedOntology("urn:restart-target");
        OWLClass missing = ontologies.getOWLDataFactory().getOWLClass(IRI.create("urn:restart-target#Missing"));
        ontologies.addAxiom(next, ontologies.getOWLDataFactory().getOWLSubClassOfAxiom(
                missing, ontologies.getOWLDataFactory().getOWLThing()));
        report = mock(JDialog.class);
        when(report.isDisplayable()).thenReturn(true);
        reportShown = new CountDownLatch(1);
        acceptRestart = true;
        duringRestart = () -> {
            verify(oldReport).dispose();
            assertEquals(1, shownReports.size());
            action.actionPerformed(new ActionEvent(this, 0, "check while notification is open"));
            assertEquals(1, shownReports.size());
        };
        active.set(next);
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        awaitReportShown();
        assertEquals(Collections.singletonList(true), restartAvailability);
        assertEquals(2, shownReports.size());
        assertTrue(shownReports.get(1).rows.stream().anyMatch(row -> row.entity.equals(missing)));
        verify(report, never()).dispose();
        verify(model, never()).applyChanges(anyList());
    }

    @Test
    public void shouldUseTheLatestOntologyWithoutStackingRestartNotifications() throws Exception {
        openReport();
        OWLOntology next = populatedOntology("urn:intermediate");
        OWLOntology latest = populatedOntology("urn:latest");
        OWLDataFactory factory = ontologies.getOWLDataFactory();
        OWLClass missing = factory.getOWLClass(IRI.create("urn:latest#Missing"));
        ontologies.addAxiom(latest, factory.getOWLSubClassOfAxiom(missing, factory.getOWLThing()));
        report = mock(JDialog.class);
        when(report.isDisplayable()).thenReturn(true);
        reportShown = new CountDownLatch(1);
        acceptRestart = true;
        duringRestart = () -> {
            active.set(latest);
            listener.handleChange(new OWLModelManagerChangeEvent(model, EventType.ACTIVE_ONTOLOGY_CHANGED));
            assertEquals(1, shownReports.size());
        };
        active.set(next);
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        awaitReportShown();
        assertEquals(Collections.singletonList(true), restartAvailability);
        assertEquals(2, shownReports.size());
        assertTrue(shownReports.get(1).rows.stream().anyMatch(row -> row.entity.equals(missing)));
    }

    @Test
    public void shouldExplainAnEmptyActiveOntologyWithoutStartingAnotherCheck() throws Exception {
        openReport();
        acceptRestart = true;
        active.set(ontologies.createOntology());
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        assertEquals(Collections.singletonList(false), restartAvailability);
        assertEquals(1, shownReports.size());
        assertFalse(action.isEnabled());
    }

    @Test
    public void shouldNotRestartWhenTheActionIsDisposedDuringTheNotification() throws Exception {
        openReport();
        acceptRestart = true;
        duringRestart = action::dispose;
        active.set(populatedOntology("urn:disposed-restart"));
        fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        assertEquals(1, shownReports.size());
        assertFalse(action.isEnabled());
    }

    @Test(timeout = 10000)
    public void shouldCancelAnOldCheckAndRestartAfterAcknowledgement() throws Exception {
        openReport();
        OWLOntology slow = spy(active.get());
        Set<OWLOntology> closure = active.get().getImportsClosure();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return closure;
        }).when(slow).getImportsClosure();
        active.set(slow);
        when(model.getOntologies()).thenReturn(Collections.singleton(slow));
        SwingUtilities.invokeAndWait(() -> action.actionPerformed(new ActionEvent(this, 0, "check")));
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            active.set(populatedOntology("urn:restart-after-inflight"));
            when(model.getOntologies()).thenAnswer(call -> ontologies.getOntologies());
            report = mock(JDialog.class);
            when(report.isDisplayable()).thenReturn(true);
            reportShown = new CountDownLatch(1);
            acceptRestart = true;
            fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
        } finally {
            release.countDown();
        }
        awaitReportShown();
        assertEquals(Collections.singletonList(true), restartAvailability);
        assertEquals(2, shownReports.size());
        assertTrue(action.isEnabled());
    }

    @Test
    public void shouldReleaseTrackingWhenAReportCloses() throws Exception {
        openReport();
        ArgumentCaptor<WindowListener> closed = ArgumentCaptor.forClass(WindowListener.class);
        verify(report).addWindowListener(closed.capture());
        SwingUtilities.invokeAndWait(() -> closed.getValue().windowClosed(
                new WindowEvent(report, WindowEvent.WINDOW_CLOSED)));
        SwingUtilities.invokeAndWait(action::dispose);
        verify(report, never()).dispose();
    }

    @Test(timeout = 10000)
    public void shouldCloseTheNativeReportAndPreventStaleNavigationAfterSwitchingOntology() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        OWLOntology checked = populatedOntology("urn:native-report");
        OWLDataFactory factory = ontologies.getOWLDataFactory();
        ontologies.addAxiom(checked, factory.getOWLSubClassOfAxiom(
                factory.getOWLClass(IRI.create("urn:native-report#Missing")), factory.getOWLThing()));
        active.set(checked);
        fire(EventType.ONTOLOGY_LOADED);
        DeclarationCheckTableModel.ReportData rows = DeclarationCheckReportPanel.rows(
                DeclarationReportOutline.of(DeclarationChecker.forcingAllChecks().check(checked)));
        OWLWorkspace workspace = mock(OWLWorkspace.class);
        OWLSelectionModel selection = mock(OWLSelectionModel.class);
        when(workspace.getOWLSelectionModel()).thenReturn(selection);
        AtomicReference<JTable> table = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(), rows);
                panel.installResolutionActions(model, checked, mock(DeclarationResolutionActions.Interaction.class));
                panel.installEntityNavigation(workspace);
                table.set(findComponent(panel, JTable.class));
                assertTrue(table.get().getRowCount() > 0);
                report = panel.createDialog(panel);
                report.setLocation(-10000, -10000);
                report.setVisible(true);
            });
            reportShown = new CountDownLatch(1);
            SwingUtilities.invokeAndWait(() -> action.actionPerformed(new ActionEvent(this, 0, "check")));
            assertTrue(reportShown.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(report.isShowing());
                assertFalse(report.isModal());
            });
            active.set(populatedOntology("urn:native-new-active"));
            fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(report.isShowing());
                assertFalse(report.isDisplayable());
                assertFalse(table.get().isEnabled());
                Rectangle cell = table.get().getCellRect(0, DeclarationCheckTableModel.ENTITY, false);
                table.get().dispatchEvent(new MouseEvent(table.get(), MouseEvent.MOUSE_CLICKED, 0, 0,
                        cell.x + 1, cell.y + 1, 2, false, MouseEvent.BUTTON1));
            });
            verify(selection, never()).setSelectedEntity(any());
            verify(workspace, never()).displayOWLEntity(any());
            verify(model, never()).applyChanges(anyList());
        } finally {
            SwingUtilities.invokeAndWait(() -> report.dispose());
        }
    }

    @Test(timeout = 15000)
    public void shouldShowOnlyOKAndReopenTheNativeReportAfterAcknowledgement() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        nativeReports = true;
        nativeRestartPrompt = true;
        openReport();
        JDialog oldReport = report;
        OWLOntology next = populatedOntology("urn:native-restart");
        OWLDataFactory factory = ontologies.getOWLDataFactory();
        OWLClass missing = factory.getOWLClass(IRI.create("urn:native-restart#Missing"));
        ontologies.addAxiom(next, factory.getOWLSubClassOfAxiom(missing, factory.getOWLThing()));
        AtomicReference<Throwable> driverFailure = new AtomicReference<>();
        AtomicReference<JDialog> informationDialog = new AtomicReference<>();
        Timer acknowledge = new Timer(25, event -> {
            for (Window window : Window.getWindows()) {
                if (!(window instanceof JDialog) || !window.isShowing()) {
                    continue;
                }
                JOptionPane information = findComponent(window, JOptionPane.class);
                if (information == null || !(information.getMessage() instanceof String)
                        || !((JDialog) window).getTitle().equals(DeclarationCheckReportPanel.TITLE)) {
                    continue;
                }
                informationDialog.set((JDialog) window);
                ((Timer) event.getSource()).stop();
                try {
                    assertEquals(JOptionPane.INFORMATION_MESSAGE, information.getMessageType());
                    assertArrayEquals(new Object[]{"OK"}, information.getOptions());
                    assertTrue(information.getMessage().toString().contains("Click OK to rerun"));
                    assertFalse(oldReport.isShowing());
                    assertEquals(1, shownReports.size());
                    JButton ok = findComponent(information, JButton.class);
                    assertNotNull(ok);
                    assertEquals("OK", ok.getText());
                    ok.doClick();
                } catch (Throwable error) {
                    driverFailure.set(error);
                    window.dispose();
                }
                break;
            }
        });
        try {
            reportShown = new CountDownLatch(1);
            active.set(next);
            SwingUtilities.invokeAndWait(acknowledge::start);
            fire(EventType.ACTIVE_ONTOLOGY_CHANGED);
            assertNull(String.valueOf(driverFailure.get()), driverFailure.get());
            awaitReportShown();
            SwingUtilities.invokeAndWait(() -> {
                assertNotSame(oldReport, report);
                assertTrue(report.isShowing());
                assertFalse(report.isModal());
                assertTrue(findComponent(report, JTable.class).getRowCount() > 0);
            });
            assertEquals(Collections.singletonList(true), restartAvailability);
            assertEquals(2, shownReports.size());
            assertTrue(shownReports.get(1).rows.stream().anyMatch(row -> row.entity.equals(missing)));
            verify(model, never()).applyChanges(anyList());
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                acknowledge.stop();
                if (informationDialog.get() != null) {
                    informationDialog.get().dispose();
                }
                report.dispose();
            });
        }
    }

    private static <T extends Component> T findComponent(Component component, Class<T> type) {
        if (type.isInstance(component)) {
            return type.cast(component);
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                T found = findComponent(child, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void openReport() throws Exception {
        reportShown = new CountDownLatch(1);
        active.set(populatedOntology("urn:report:" + ontologies.getOntologies().size()));
        fire(EventType.ONTOLOGY_LOADED);
        SwingUtilities.invokeAndWait(() -> action.actionPerformed(new ActionEvent(this, 0, "check")));
        awaitReportShown();
    }

    private void awaitReportShown() throws Exception {
        assertTrue(reportShown.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> { });
    }

    private OWLOntology populatedOntology(String iri) throws Exception {
        OWLOntology ontology = ontologies.createOntology(IRI.create(iri));
        ontologies.addAxiom(ontology, ontologies.getOWLDataFactory().getOWLDeclarationAxiom(
                ontologies.getOWLDataFactory().getOWLClass(IRI.create(iri + "#Entity"))));
        return ontology;
    }

    private void fireContent(OWLOntologyChange change) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ontologies.applyChange(change);
            try {
                contentListener.ontologiesChanged(Collections.singletonList(change));
            } catch (OWLException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    private void fire(EventType type) throws Exception {
        SwingUtilities.invokeAndWait(() -> listener.handleChange(new OWLModelManagerChangeEvent(model, type)));
    }
}
