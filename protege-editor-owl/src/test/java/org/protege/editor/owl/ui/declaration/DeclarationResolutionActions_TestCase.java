package org.protege.editor.owl.ui.declaration;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.protege.editor.owl.model.OWLModelManager;
import org.protege.editor.owl.model.declaration.*;
import org.protege.editor.owl.model.declaration.detection.DeclarationChecker;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.protege.editor.owl.model.declaration.resolution.DeclarationResolutionPlanner;
import org.protege.editor.owl.ui.declaration.DeclarationResolutionActions.DestinationChoice;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import javax.swing.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.protege.editor.owl.ui.declaration.DeclarationCheckTableModel.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

/** Drives the real toolbar on the EDT without opening native dialogs. */
public class DeclarationResolutionActions_TestCase {

    private OWLOntologyManager ontologies;
    private OWLDataFactory factory;
    private OWLOntology root;
    private OWLOntology owner;
    private OWLClass missing;
    private OWLClass misplaced;
    private OWLModelManager model;
    private final List<List<OWLOntologyChange>> batches = new ArrayList<>();
    private final AtomicInteger refreshes = new AtomicInteger();
    private final Prompts prompts = new Prompts();
    private JTable table;
    private DeclarationCheckReportPanel panel;
    private DeclarationResolutionActions actions;

    @Before
    public void setUp() throws Exception {
        ontologies = OWLManager.createOWLOntologyManager();
        factory = ontologies.getOWLDataFactory();
        root = ontologies.createOntology(IRI.create("http://example.org/root"));
        owner = ontologies.createOntology(IRI.create("http://example.org/owner"));
        ontologies.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(
                owner.getOntologyID().getOntologyIRI().get())));
        missing = factory.getOWLClass(IRI.create("http://example.org/owner#Missing"));
        misplaced = factory.getOWLClass(IRI.create("http://example.org/owner#Misplaced"));
        ontologies.addAxiom(root, factory.getOWLSubClassOfAxiom(missing, factory.getOWLThing()));
        ontologies.addAxiom(root, factory.getOWLDeclarationAxiom(misplaced));
        model = mock(OWLModelManager.class);
        when(model.getActiveOntology()).thenReturn(root);
        when(model.getOWLOntologyManager()).thenReturn(ontologies);
        when(model.isMutable(any())).thenReturn(true);
        doAnswer(call -> {
            List<OWLOntologyChange> changes = call.getArgument(0);
            batches.add(new ArrayList<>(changes));
            ontologies.applyChanges(changes);
            return null;
        }).when(model).applyChanges(anyList());
        prompts.target = owner;
        SwingUtilities.invokeAndWait(() -> {
            panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(), rows());
            table = findTable(panel);
            actions = new DeclarationResolutionActions(model, root, table, updated -> {
                assertTrue(SwingUtilities.isEventDispatchThread());
                refreshes.incrementAndGet();
                panel.setReport(updated);
            }, prompts);
        });
    }

    @After
    public void dispose() throws Exception {
        SwingUtilities.invokeAndWait(() -> actions.dispose());
    }

    @Test
    public void shouldEnableSelectedOnlyForFindingsAndAllForAnyFindings() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(button("Manually fix…").isEnabled());
            assertFalse(button("Apply suggested fixes…").isEnabled());
            assertEquals(2, table.getRowCount()); // Counts/messages are not selectable findings.
            table.setRowSelectionInterval(0, 0);
            assertTrue(button("Manually fix…").isEnabled());
            assertTrue(button("Apply suggested fixes…").isEnabled());
            table.clearSelection();
            assertFalse(button("Apply suggested fixes…").isEnabled());
        });
    }

    @Test
    public void shouldResolveOnlySelectedMissingThroughModelManagerAndRefresh() throws Exception {
        clickSelected(0);
        assertEquals(1, batches.size());
        assertEquals(1, batches.get(0).size());
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(missing)));
        assertTrue(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertEquals(1, refreshes.get());
        assertTrue(prompts.errors.isEmpty());
    }

    @Test
    public void shouldResolveMisplacedWithoutAskingForMissingDestination() throws Exception {
        clickSelected(1);
        assertEquals(0, prompts.choices);
        assertEquals(1, batches.size());
        assertTrue(root.getDeclarationAxioms(misplaced).isEmpty());
        assertFalse(owner.getDeclarationAxioms(misplaced).isEmpty());
    }

    @Test
    public void shouldResolveAllAsOneUndoableBatchAndDisableCleanReport() throws Exception {
        prompts.duringConfirmation = () -> assertTrue(batches.isEmpty());
        resolveAll();
        assertEquals(1, batches.size());
        assertEquals(3, batches.get(0).size());
        assertEquals(2, prompts.preview.getFindingCount());
        assertTrue(DeclarationChecker.forcingAllChecks().check(root).isEmpty());
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(button("Manually fix…").isEnabled());
            assertFalse(button("Apply suggested fixes…").isEnabled());
        });
    }

    @Test
    public void shouldNotApplyAnythingWhenDestinationChoiceIsCancelled() throws Exception {
        prompts.target = null;
        resolveAll();
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(0, refreshes.get());
    }

    @Test
    public void shouldNotApplyAnythingWhenPreviewIsCancelled() throws Exception {
        prompts.approve = false;
        resolveAll();
        assertNotNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(0, refreshes.get());
    }

    @Test
    public void shouldRejectStaleReportThenAllowExplicitRefresh() throws Exception {
        ontologies.addAxiom(owner, factory.getOWLDeclarationAxiom(missing));
        clickSelected(0);
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
        click("Rerun check");
        assertEquals(1, refreshes.get());
        assertEquals(1, table.getRowCount());
        assertEquals(misplaced, ((DeclarationCheckTableModel) table.getModel()).row(0).entity);
    }

    @Test
    public void shouldRefuseRepairsIfTheUserSwitchesOntologiesWhileTheReportIsOpen() throws Exception {
        when(model.getActiveOntology()).thenReturn(owner);
        resolveAll();
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertEquals(0, prompts.choices);
        assertEquals(1, prompts.errors.size());
        assertTrue(prompts.errors.get(0).contains("active ontology has changed"));
    }

    @Test
    public void shouldRefuseRepairsIfTheReportedOntologyIsClosed() throws Exception {
        ontologies.removeOntology(root);
        resolveAll();
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertEquals(0, prompts.choices);
        assertEquals(1, prompts.errors.size());
        assertTrue(prompts.errors.get(0).contains("was closed"));
    }

    @Test
    public void shouldRefuseWhenActiveOntologyChangesDuringConfirmation() throws Exception {
        prompts.duringConfirmation = () -> when(model.getActiveOntology()).thenReturn(owner);
        resolveAll();
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
    }

    @Test
    public void shouldRefuseWhenSourceBecomesReadOnlyDuringConfirmation() throws Exception {
        prompts.duringConfirmation = () -> when(model.isMutable(root)).thenReturn(false);
        resolveAll();
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
    }

    @Test
    public void shouldRefuseChangedDeclarationAnnotationsAfterPreview() throws Exception {
        prompts.duringConfirmation = () -> {
            ontologies.removeAxiom(root, factory.getOWLDeclarationAxiom(misplaced));
            ontologies.addAxiom(root, factory.getOWLDeclarationAxiom(misplaced, Collections.singleton(
                    factory.getOWLAnnotation(factory.getRDFSLabel(), factory.getOWLLiteral("new annotation")))));
        };
        clickSelected(1);
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
        assertTrue(owner.getDeclarationAxioms(misplaced).isEmpty());
    }

    @Test
    public void shouldReportApplyFailureWithoutClaimingNoEditsWereMade() throws Exception {
        doThrow(new IllegalStateException("application failed")).when(model).applyChanges(anyList());
        resolveAll();
        assertEquals(1, prompts.errors.size());
        assertTrue(prompts.errors.get(0).contains("Some edits may have been applied"));
    }

    @Test
    public void shouldKeepTheEdtResponsiveWhilePlanning() throws Exception {
        java.util.Set<OWLOntology> closure = root.getImportsClosure();
        OWLOntology slowRoot = spy(root);
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            if (!SwingUtilities.isEventDispatchThread()) {
                entered.countDown();
                assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS));
            }
            return closure;
        }).when(slowRoot).getImportsClosure();
        when(model.getActiveOntology()).thenReturn(slowRoot);
        // Mockito spies have identity-based equality; expose that same root in the UI inventory.
        OWLOntologyManager visibleManager = mock(OWLOntologyManager.class);
        when(visibleManager.getOntologies()).thenReturn(Collections.singleton(slowRoot));
        when(model.getOWLOntologyManager()).thenReturn(visibleManager);
        SwingUtilities.invokeAndWait(() -> {
            actions.dispose();
            actions = new DeclarationResolutionActions(model, slowRoot, table,
                    panel::setReport, prompts);
            table.setRowSelectionInterval(0, 0);
            button("Manually fix…").doClick();
        });
        try {
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(actions.isBusy());
                assertFalse(button("Manually fix…").isEnabled());
                assertFalse(button("Apply suggested fixes…").isEnabled());
                assertFalse(button("Rerun check").isEnabled());
                assertFalse(table.isEnabled());
                List<? extends RowSorter.SortKey> keys = table.getRowSorter().getSortKeys();
                table.getRowSorter().toggleSortOrder(DESTINATION);
                assertEquals(keys, table.getRowSorter().getSortKeys());
            });
        } finally {
            release.countDown();
        }
        awaitIdle();
        assertEquals(1, batches.size());
    }

    @Test
    public void shouldNotApplyAfterTheReportClosesDuringPreview() throws Exception {
        prompts.duringConfirmation = () -> actions.dispose();
        resolveAll();
        assertTrue(batches.isEmpty());
        assertTrue(prompts.errors.isEmpty());
    }

    @Test
    public void shouldPromptForEveryMissingEntityWithIndependentTargetsAndFirstMentionSuggestions() throws Exception {
        OWLClass another = factory.getOWLClass(IRI.create("http://example.org/Another"));
        ontologies.addAxiom(owner, factory.getOWLSubClassOfAxiom(another, factory.getOWLThing()));
        prompts.chosenTargets.put(missing, root);
        prompts.chosenTargets.put(another, owner);
        click("Rerun check");
        resolveAll();
        assertEquals(2, prompts.choices);
        assertEquals(Optional.of(root.getOntologyID()), prompts.suggestions.get(missing));
        assertEquals(Optional.of(owner.getOntologyID()), prompts.suggestions.get(another));
        assertTrue(root.containsAxiom(factory.getOWLDeclarationAxiom(missing)));
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(another)));
        assertTrue(root.getDeclarationAxioms(another).isEmpty());
        assertEquals(1, batches.size());
    }

    @Test
    public void shouldCancelTheWholeBatchWhenASecondEntityChoiceIsCancelled() throws Exception {
        OWLClass another = factory.getOWLClass(IRI.create("http://example.org/Another"));
        ontologies.addAxiom(owner, factory.getOWLSubClassOfAxiom(another, factory.getOWLThing()));
        prompts.cancelOnChoice = 2;
        click("Rerun check");
        resolveAll();
        assertEquals(2, prompts.choices);
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
        assertTrue(owner.getDeclarationAxioms(another).isEmpty());
    }

    @Test
    public void shouldSkipAMissingFindingAndContinueWithMisplacedRepairs() throws Exception {
        prompts.skipped.add(missing);
        resolveAll();
        assertEquals(1, prompts.choices);
        assertEquals(1, prompts.misplacedChoices);
        assertEquals(1, prompts.preview.getFindingCount());
        assertEquals(Collections.singletonMap(misplaced, owner), prompts.preview.getDestinations());
        assertEquals(1, batches.size());
        assertEquals(2, batches.get(0).size());
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
        assertTrue(owner.getDeclarationAxioms(missing).isEmpty());
        assertTrue(root.getDeclarationAxioms(misplaced).isEmpty());
        assertFalse(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(DeclarationChecker.forcingAllChecks().check(root).getMissing().getFindings().stream()
                .anyMatch(finding -> finding.getEntity().equals(missing)));
        assertEquals(1, refreshes.get());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
        assertTrue(prompts.informationMessages.isEmpty());
    }

    @Test
    public void shouldKeepEarlierMissingChoicesWhenAMisplacedFindingIsSkipped() throws Exception {
        prompts.skipped.add(misplaced);
        resolveAll();
        assertEquals(Collections.singletonMap(missing, owner), prompts.preview.getDestinations());
        assertEquals(1, prompts.preview.getFindingCount());
        assertEquals(1, batches.size());
        assertEquals(1, batches.get(0).size());
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(missing)));
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(DeclarationChecker.forcingAllChecks().check(root).getMisplaced().getFindings().stream()
                .anyMatch(finding -> finding.getEntity().equals(misplaced)));
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
        assertTrue(prompts.informationMessages.isEmpty());
    }

    @Test
    public void shouldKeepMissingChoicesBeforeAndAfterASkipWithContinuousProgress() throws Exception {
        OWLClass first = factory.getOWLClass(IRI.create("http://example.org/owner#AFirst"));
        OWLClass last = factory.getOWLClass(IRI.create("http://example.org/owner#ZLast"));
        ontologies.addAxiom(root, factory.getOWLSubClassOfAxiom(first, factory.getOWLThing()));
        ontologies.addAxiom(root, factory.getOWLSubClassOfAxiom(last, factory.getOWLThing()));
        prompts.skipped.add(missing);
        prompts.chosenTargets.put(first, root);
        prompts.chosenTargets.put(last, owner);
        click("Rerun check");
        prompts.duringConfirmation = () -> assertTrue(batches.isEmpty());
        resolveAll();
        assertEquals(3, prompts.choices);
        assertEquals(1, prompts.misplacedChoices);
        assertEquals(3, prompts.preview.getFindingCount());
        assertEquals(3, prompts.preview.getDestinations().size());
        assertEquals(root, prompts.preview.getDestinations().get(first));
        assertEquals(owner, prompts.preview.getDestinations().get(last));
        assertFalse(prompts.preview.getDestinations().containsKey(missing));
        assertEquals(1, batches.size());
        assertTrue(root.containsAxiom(factory.getOWLDeclarationAxiom(first)));
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(last)));
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
        assertTrue(owner.getDeclarationAxioms(missing).isEmpty());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
    }

    @Test
    public void shouldContinueAfterSkippingAMisplacedFindingInTheMiddle() throws Exception {
        OWLClass first = factory.getOWLClass(IRI.create("http://example.org/owner#AFirst"));
        OWLClass last = factory.getOWLClass(IRI.create("http://example.org/owner#ZLast"));
        ontologies.addAxiom(root, factory.getOWLDeclarationAxiom(first));
        ontologies.addAxiom(root, factory.getOWLDeclarationAxiom(last));
        prompts.skipped.add(misplaced);
        click("Rerun check");
        resolveAll();
        assertEquals(1, prompts.choices);
        assertEquals(3, prompts.misplacedChoices);
        assertEquals(3, prompts.preview.getFindingCount());
        assertFalse(prompts.preview.getDestinations().containsKey(misplaced));
        assertEquals(1, batches.size());
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(first)));
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(last)));
        assertTrue(root.getDeclarationAxioms(first).isEmpty());
        assertTrue(root.getDeclarationAxioms(last).isEmpty());
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
    }

    @Test
    public void shouldNotifyAndKeepTheReportWhenEverySelectedFindingIsSkipped() throws Exception {
        prompts.skipped.add(missing);
        prompts.skipped.add(misplaced);
        selectRows(0, 1);
        click("Manually fix…");
        assertEquals(1, prompts.choices);
        assertEquals(1, prompts.misplacedChoices);
        assertEquals(Collections.singletonList("All selected issues were skipped. No changes were made."),
                prompts.informationMessages);
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(0, refreshes.get());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(2, table.getRowCount());
            assertEquals(2, table.getSelectedRowCount());
            assertTrue(button("Manually fix…").isEnabled());
        });
    }

    @Test
    public void shouldNotifyWhenTheOnlySelectedMissingOrMisplacedFindingIsSkipped() throws Exception {
        prompts.skipped.add(missing);
        prompts.skipped.add(misplaced);
        for (int modelIndex = 0; modelIndex < 2; modelIndex++) {
            selectRows(modelIndex);
            click("Manually fix…");
            assertEquals(modelIndex + 1, prompts.informationMessages.size());
            assertEquals("All selected issues were skipped. No changes were made.",
                    prompts.informationMessages.get(modelIndex));
        }
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(0, refreshes.get());
        assertTrue(prompts.errors.isEmpty());
        verify(model, never()).applyChanges(anyList());
    }

    @Test
    public void shouldNotReportAllSkippedWhenTheLastDestinationDialogIsCancelled() throws Exception {
        prompts.skipped.add(missing);
        prompts.cancelOnMisplacedChoice = 1;
        resolveAll();
        assertEquals(1, prompts.choices);
        assertEquals(1, prompts.misplacedChoices);
        assertTrue(prompts.informationMessages.isEmpty());
        assertTrue(prompts.errors.isEmpty());
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(0, refreshes.get());
        verify(model, never()).applyChanges(anyList());
    }

    @Test
    public void shouldSkipOnlyTheSelectedTypedEntityAfterSorting() throws Exception {
        IRI twinIri = IRI.create("http://example.org/owner#Twin");
        OWLClass clazz = factory.getOWLClass(twinIri);
        OWLNamedIndividual individual = factory.getOWLNamedIndividual(twinIri);
        ontologies.addAxiom(root, factory.getOWLClassAssertionAxiom(clazz, individual));
        prompts.skipped.add(clazz);
        prompts.chosenTargets.put(individual, root);
        click("Rerun check");
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckTableModel report = (DeclarationCheckTableModel) table.getModel();
            for (int row = 0; row < report.getRowCount(); row++) {
                if (report.row(row).entity.equals(clazz) || report.row(row).entity.equals(individual)) {
                    int view = table.convertRowIndexToView(row);
                    table.addRowSelectionInterval(view, view);
                }
            }
            table.getRowSorter().toggleSortOrder(ENTITY);
        });
        click("Manually fix…");
        assertEquals(2, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertEquals(1, prompts.preview.getFindingCount());
        assertEquals(Collections.singletonMap(individual, root), prompts.preview.getDestinations());
        assertEquals(1, batches.size());
        assertEquals(1, batches.get(0).size());
        assertTrue(root.containsAxiom(factory.getOWLDeclarationAxiom(individual)));
        assertTrue(root.getDeclarationAxioms(clazz).isEmpty());
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
    }

    @Test
    public void shouldStillAllowCancellingTheFinalPreviewAfterSkipping() throws Exception {
        prompts.skipped.add(missing);
        prompts.approve = false;
        resolveAll();
        assertNotNull(prompts.preview);
        assertEquals(1, prompts.preview.getFindingCount());
        assertTrue(batches.isEmpty());
        assertEquals(0, refreshes.get());
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
    }

    @Test
    public void shouldRejectOntologyChangesWhileSkippingWithoutApplyingEarlierChoices() throws Exception {
        prompts.skipped.add(misplaced);
        prompts.duringMisplacedChoice = () -> ontologies.addAxiom(root, factory.getOWLDeclarationAxiom(missing));
        resolveAll();
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertEquals(1, prompts.errors.size());
        assertTrue(owner.getDeclarationAxioms(missing).isEmpty());
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
    }

    @Test
    public void shouldCancelTheBatchOnDialogCloseAfterSkipsAndAcceptedChoices() throws Exception {
        OWLClass first = factory.getOWLClass(IRI.create("http://example.org/owner#AFirst"));
        OWLClass last = factory.getOWLClass(IRI.create("http://example.org/owner#ZLast"));
        ontologies.addAxiom(root, factory.getOWLSubClassOfAxiom(first, factory.getOWLThing()));
        ontologies.addAxiom(root, factory.getOWLSubClassOfAxiom(last, factory.getOWLThing()));
        prompts.skipped.add(first);
        prompts.cancelOnChoice = 3;
        click("Rerun check");
        resolveAll();
        assertEquals(3, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertTrue(owner.getDeclarationAxioms(missing).isEmpty());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
    }

    @Test
    public void shouldRejectOntologyChangesDuringIndividualDestinationChoice() throws Exception {
        prompts.duringChoice = () -> ontologies.addAxiom(root, factory.getOWLDeclarationAxiom(missing));
        resolveAll();
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertEquals(1, prompts.errors.size());
    }

    @Test
    public void shouldSuggestTheCurrentOntologyForSiblingMentionsAndAllowAnOverride() throws Exception {
        OWLOntology sibling = ontologies.createOntology(IRI.create("http://example.org/sibling"));
        ontologies.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(
                sibling.getOntologyID().getOntologyIRI().get())));
        OWLClass ambiguous = factory.getOWLClass(IRI.create("http://example.org/Ambiguous"));
        ontologies.addAxiom(owner, factory.getOWLSubClassOfAxiom(ambiguous, factory.getOWLThing()));
        ontologies.addAxiom(sibling, factory.getOWLSubClassOfAxiom(ambiguous, factory.getOWLThing()));
        click("Rerun check");
        resolveAll();
        assertEquals(Optional.of(root.getOntologyID()), prompts.suggestions.get(ambiguous));
        assertEquals(2, prompts.choices);
        assertEquals(1, batches.size());
        assertEquals(owner, prompts.preview.getDestinations().get(ambiguous));
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(ambiguous)));
        assertTrue(root.getDeclarationAxioms(ambiguous).isEmpty());
    }

    @Test
    public void shouldAskForEachMisplacedEntityAndHonorIndependentDestinations() throws Exception {
        OWLOntology alternative = ontologies.createOntology(IRI.create("http://example.org/alternative"));
        ontologies.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(
                alternative.getOntologyID().getOntologyIRI().get())));
        OWLClass another = factory.getOWLClass(IRI.create("http://example.org/owner#Another"));
        ontologies.addAxiom(root, factory.getOWLDeclarationAxiom(another));
        prompts.chosenTargets.put(another, alternative);
        click("Rerun check");
        resolveAll();
        assertEquals(2, prompts.misplacedChoices);
        assertEquals(Optional.of(owner.getOntologyID()), prompts.suggestions.get(another));
        assertEquals(Optional.of(owner.getOntologyID()), prompts.suggestions.get(misplaced));
        assertFalse(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertFalse(alternative.getDeclarationAxioms(another).isEmpty());
        assertTrue(owner.getDeclarationAxioms(another).isEmpty());
        assertTrue(root.getDeclarationAxioms(another).isEmpty());
        assertEquals(1, batches.size());
    }

    @Test
    public void shouldApplyNoRepairsWhenAMisplacedDestinationIsCancelled() throws Exception {
        prompts.cancelOnMisplacedChoice = 1;
        resolveAll();
        assertEquals(1, prompts.choices);
        assertEquals(1, prompts.misplacedChoices);
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertTrue(owner.getDeclarationAxioms(missing).isEmpty());
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
    }

    @Test
    public void shouldRejectChangesDuringTheMisplacedDestinationPrompt() throws Exception {
        prompts.duringMisplacedChoice = () -> ontologies.addAxiom(owner, factory.getOWLDeclarationAxiom(misplaced));
        resolveAll();
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertEquals(1, prompts.errors.size());
    }

    @Test
    public void shouldOrderResolutionActionsAsRequested() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            java.awt.Component[] controls = actions.getToolbar().getComponents();
            assertEquals("Apply suggested fixes…", ((JButton) controls[0]).getText());
            assertEquals("Manually fix…", ((JButton) controls[1]).getText());
            assertEquals("Rerun check", ((JButton) controls[2]).getText());
            assertEquals(3, java.util.Arrays.stream(controls).filter(JButton.class::isInstance).count());
            assertFalse(button("Apply suggested fixes…").isEnabled());
        });
    }

    @Test
    public void shouldKeepEveryResolutionButtonVisibleAtTheReportPreferredSize() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            panel.add(actions.getToolbar(), java.awt.BorderLayout.SOUTH);
            java.awt.Font originalFont = button("Rerun check").getFont();
            for (float size : new float[]{originalFont.getSize2D(), 24f}) {
                for (java.awt.Component control : actions.getToolbar().getComponents()) {
                    if (control instanceof JButton) {
                        control.setFont(originalFont.deriveFont(size));
                    }
                }
                assertTrue(panel.getPreferredSize().width >= 800);
                assertTrue(panel.getPreferredSize().width >= actions.getToolbar().getPreferredSize().width);
                panel.setSize(panel.getPreferredSize());
                panel.doLayout();
                actions.getToolbar().doLayout();
                int firstRow = button("Manually fix…").getY();
                for (java.awt.Component control : actions.getToolbar().getComponents()) {
                    if (control instanceof JButton) {
                        assertEquals("Button wrapped out of the toolbar: " + ((JButton) control).getText(),
                                firstRow, control.getY());
                        assertTrue(control.getX() + control.getWidth() <= actions.getToolbar().getWidth());
                        assertTrue(control.getY() + control.getHeight() <= actions.getToolbar().getHeight());
                    }
                }
            }
        });
    }

    @Test
    public void shouldAcceptOnlyTheSortedSelectedMissingSuggestionAfterConfirmation() throws Exception {
        prompts.approve = false;
        SwingUtilities.invokeAndWait(() -> table.getRowSorter().toggleSortOrder(ISSUE));
        selectRows(0);
        click("Apply suggested fixes…");
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertEquals(1, prompts.preview.getFindingCount());
        assertEquals(Collections.singletonMap(missing, root), prompts.preview.getDestinations());
        assertTrue(batches.isEmpty());
        assertEquals(0, refreshes.get());
        prompts.approve = true;
        click("Apply suggested fixes…");
        assertEquals(1, batches.size());
        assertEquals(1, batches.get(0).size());
        assertTrue(root.containsAxiom(factory.getOWLDeclarationAxiom(missing)));
        assertTrue(owner.getDeclarationAxioms(missing).isEmpty());
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertEquals(1, refreshes.get());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
        SwingUtilities.invokeAndWait(() -> assertFalse(button("Apply suggested fixes…").isEnabled()));
    }

    @Test
    public void shouldApplyAnOwnershipBasedMissingSuggestionWithoutProducingAMisplacedFinding() throws Exception {
        OWLClass shared = factory.getOWLClass(IRI.create("http://example.org/owner#Shared"));
        for (String name : new String[]{"left", "right"}) {
            OWLOntology member = ontologies.createOntology(IRI.create("http://example.org/" + name));
            ontologies.applyChange(new AddImport(root,
                    factory.getOWLImportsDeclaration(member.getOntologyID().getOntologyIRI().get())));
            ontologies.addAxiom(member, factory.getOWLSubClassOfAxiom(shared, factory.getOWLThing()));
        }
        click("Rerun check");
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckTableModel report = (DeclarationCheckTableModel) table.getModel();
            for (int i = 0; i < report.getRowCount(); i++) {
                if (report.row(i).entity.equals(shared)) {
                    assertEquals(Optional.of(owner.getOntologyID()), report.row(i).destination);
                    table.setRowSelectionInterval(table.convertRowIndexToView(i), table.convertRowIndexToView(i));
                }
            }
            assertEquals(1, table.getSelectedRowCount());
        });
        click("Apply suggested fixes…");
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertEquals(Collections.singletonMap(shared, owner), prompts.preview.getDestinations());
        assertEquals(1, batches.size());
        assertEquals(1, batches.get(0).size());
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(shared)));
        assertTrue(root.getDeclarationAxioms(shared).isEmpty());
        DeclarationReport after = DeclarationChecker.forcingAllChecks().check(root);
        assertFalse(after.getMissing().getFindings().stream().anyMatch(finding -> finding.getEntity().equals(shared)));
        assertFalse(after.getMisplaced().getFindings().stream().anyMatch(finding -> finding.getEntity().equals(shared)));
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckTableModel report = (DeclarationCheckTableModel) table.getModel();
            for (int i = 0; i < report.getRowCount(); i++) {
                assertNotEquals(shared, report.row(i).entity);
            }
        });
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
    }

    @Test
    public void shouldAcceptOnlyTheSelectedMisplacedSuggestionWithoutDestinationPrompts() throws Exception {
        selectRows(1);
        prompts.duringConfirmation = () -> assertTrue(batches.isEmpty());
        click("Apply suggested fixes…");
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertEquals(Collections.singletonMap(misplaced, owner), prompts.preview.getDestinations());
        assertEquals(1, batches.size());
        assertEquals(2, batches.get(0).size());
        assertTrue(root.getDeclarationAxioms(misplaced).isEmpty());
        assertFalse(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
    }

    @Test
    public void shouldAcceptExactlyTheTypedMultiSelectionAfterSortingAsOneBatch() throws Exception {
        IRI twinIri = IRI.create("http://example.org/owner#Twin");
        OWLClass clazz = factory.getOWLClass(twinIri);
        OWLNamedIndividual individual = factory.getOWLNamedIndividual(twinIri);
        ontologies.addAxiom(root, factory.getOWLClassAssertionAxiom(clazz, individual));
        ontologies.addAxiom(owner, factory.getOWLSubClassOfAxiom(clazz, factory.getOWLThing()));
        click("Rerun check");
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckTableModel report = (DeclarationCheckTableModel) table.getModel();
            for (int row = 0; row < report.getRowCount(); row++) {
                if (report.row(row).entity.equals(clazz) || report.row(row).entity.equals(individual)) {
                    int view = table.convertRowIndexToView(row);
                    table.addRowSelectionInterval(view, view);
                }
            }
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.getRowSorter().toggleSortOrder(ISSUE);
            assertEquals(2, table.getSelectedRowCount());
        });
        List<? extends RowSorter.SortKey> keys = table.getRowSorter().getSortKeys();
        prompts.approve = false;
        click("Apply suggested fixes…");
        assertEquals(2, prompts.preview.getFindingCount());
        assertEquals(2, prompts.preview.getDestinations().size());
        assertEquals(owner, prompts.preview.getDestinations().get(clazz));
        assertEquals(root, prompts.preview.getDestinations().get(individual));
        assertTrue(batches.isEmpty());
        prompts.approve = true;
        click("Apply suggested fixes…");
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertEquals(1, batches.size());
        assertEquals(2, batches.get(0).size());
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(clazz)));
        assertTrue(root.containsAxiom(factory.getOWLDeclarationAxiom(individual)));
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
        assertTrue(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(keys, table.getRowSorter().getSortKeys());
            assertEquals(0, table.getSelectedRowCount());
            assertFalse(button("Apply suggested fixes…").isEnabled());
        });
    }

    @Test
    public void shouldRejectTheEntireSelectedBatchIfAnySelectedSuggestionIsReadOnly() throws Exception {
        when(model.isMutable(owner)).thenReturn(false);
        selectRows(0, 1);
        click("Apply suggested fixes…");
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
        assertTrue(prompts.errors.get(0).contains("not editable"));
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
    }

    @Test
    public void shouldAcceptSelectedEvenWhenAnUnselectedSuggestionIsReadOnly() throws Exception {
        when(model.isMutable(owner)).thenReturn(false);
        selectRows(0);
        click("Apply suggested fixes…");
        assertEquals(Collections.singletonMap(missing, root), prompts.preview.getDestinations());
        assertEquals(1, batches.size());
        assertTrue(root.containsAxiom(factory.getOWLDeclarationAxiom(missing)));
        assertFalse(root.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
    }

    @Test
    public void shouldRejectAcceptedSelectionWhenTheReportIsStale() throws Exception {
        selectRows(0);
        ontologies.addAxiom(owner, factory.getOWLDeclarationAxiom(missing));
        click("Apply suggested fixes…");
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
    }

    @Test
    public void shouldRejectSelectedFindingsWithoutARecordedSuggestion() throws Exception {
        MissingDeclarationFinding original = DeclarationChecker.forcingAllChecks().check(root)
                .getMissing().getFindings().get(0);
        MissingDeclarationFinding absent = MissingDeclarationFinding.create(missing,
                original.getMentioningOntologies(), Optional.empty());
        SwingUtilities.invokeAndWait(() -> panel.setReport(DeclarationCheckReportPanel.rows(
                DeclarationReportOutline.of(DeclarationReport.get(
                        MissingDeclarationReport.get(Collections.singletonList(absent)),
                        MisplacedDeclarationReport.get(Collections.emptyList()))))));
        selectRows(0);
        click("Apply suggested fixes…");
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
        assertTrue(prompts.errors.get(0).contains("Manually fix…"));
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
    }

    @Test
    public void shouldAcceptAllSuggestionsAndPreviewWithoutDestinationPromptsOrImmediateEdits() throws Exception {
        prompts.approve = false;
        SwingUtilities.invokeAndWait(() -> table.setRowSelectionInterval(0, 0)); // Accept all ignores selection.
        prompts.duringConfirmation = () -> assertTrue(batches.isEmpty());
        acceptAll();
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertNotNull(prompts.preview);
        assertEquals(2, prompts.preview.getFindingCount());
        assertEquals(root, prompts.preview.getDestinations().get(missing));
        assertEquals(owner, prompts.preview.getDestinations().get(misplaced));
        assertTrue(batches.isEmpty());
        assertTrue(prompts.errors.isEmpty());
    }

    @Test
    public void shouldApplyAcceptedSuggestionsAsOneBatchOnlyAfterConfirmation() throws Exception {
        acceptAll();
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertEquals(1, batches.size());
        assertEquals(3, batches.get(0).size());
        assertFalse(root.getDeclarationAxioms(missing).isEmpty());
        assertFalse(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertTrue(root.getDeclarationAxioms(misplaced).isEmpty());
        assertEquals(1, refreshes.get());
    }

    @Test
    public void shouldPreviewAndConfirmTheCurrentOntologyDefaultForAmbiguousSuggestions() throws Exception {
        OWLOntology sibling = ontologies.createOntology(IRI.create("http://example.org/sibling"));
        ontologies.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(
                sibling.getOntologyID().getOntologyIRI().get())));
        OWLClass ambiguous = factory.getOWLClass(IRI.create("urn:ambiguous"));
        ontologies.addAxiom(owner, factory.getOWLSubClassOfAxiom(ambiguous, factory.getOWLThing()));
        ontologies.addAxiom(sibling, factory.getOWLSubClassOfAxiom(ambiguous, factory.getOWLThing()));
        prompts.approve = false;
        click("Rerun check");
        acceptAll();
        assertTrue(batches.isEmpty());
        assertNotNull(prompts.preview);
        assertEquals(root, prompts.preview.getDestinations().get(ambiguous));
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
        assertTrue(root.getDeclarationAxioms(ambiguous).isEmpty());
        prompts.approve = true;
        acceptAll();
        assertEquals(1, batches.size());
        assertTrue(root.containsAxiom(factory.getOWLDeclarationAxiom(ambiguous)));
        assertTrue(owner.getDeclarationAxioms(ambiguous).isEmpty());
        assertTrue(sibling.getDeclarationAxioms(ambiguous).isEmpty());
    }

    @Test
    public void shouldNotAcceptAReadOnlyCurrentOntologyDefault() throws Exception {
        OWLOntology sibling = ontologies.createOntology(IRI.create("http://example.org/sibling"));
        ontologies.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(
                sibling.getOntologyID().getOntologyIRI().get())));
        OWLClass ambiguous = factory.getOWLClass(IRI.create("urn:ambiguous"));
        ontologies.addAxiom(owner, factory.getOWLSubClassOfAxiom(ambiguous, factory.getOWLThing()));
        ontologies.addAxiom(sibling, factory.getOWLSubClassOfAxiom(ambiguous, factory.getOWLThing()));
        when(model.isMutable(root)).thenReturn(false);
        click("Rerun check");
        acceptAll();
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertEquals(1, prompts.errors.size());
        assertTrue(prompts.errors.get(0).contains("not editable"));
        assertTrue(root.getDeclarationAxioms(ambiguous).isEmpty());
    }

    @Test
    public void shouldRejectAcceptAllIfASuggestedOntologyIsReadOnly() throws Exception {
        when(model.isMutable(owner)).thenReturn(false);
        acceptAll();
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertEquals(1, prompts.errors.size());
        assertTrue(prompts.errors.get(0).contains("not editable"));
    }

    @Test
    public void shouldRejectAcceptAllWhenTheReportIsStale() throws Exception {
        ontologies.addAxiom(owner, factory.getOWLDeclarationAxiom(missing));
        acceptAll();
        assertTrue(batches.isEmpty());
        assertNull(prompts.preview);
        assertEquals(1, prompts.errors.size());
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
    }

    @Test
    public void shouldRecheckAcceptedSuggestionsAfterThePreview() throws Exception {
        prompts.duringConfirmation = () -> when(model.isMutable(owner)).thenReturn(false);
        acceptAll();
        assertNotNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
    }

    @Test(timeout = 30_000)
    public void shouldPreviewThousandsOfAcceptedSuggestionsWithoutPerEntityPrompts() throws Exception {
        for (int i = 0; i < 2_000; i++) {
            OWLClass entity = factory.getOWLClass(IRI.create("http://example.org/root#Scale" + i));
            ontologies.addAxiom(root, factory.getOWLSubClassOfAxiom(entity, factory.getOWLThing()));
        }
        prompts.approve = false;
        click("Rerun check");
        acceptAll();
        assertNotNull(prompts.preview);
        assertEquals(2_002, prompts.preview.getFindingCount());
        assertEquals(2_003, prompts.preview.getChanges().size());
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertTrue(batches.isEmpty());
    }

    @Test
    public void shouldShowTheRecordedPlacementAndRejectItIfItHasBecomeStale() throws Exception {
        MissingDeclarationFinding original = DeclarationChecker.forcingAllChecks().check(root)
                .getMissing().getFindings().get(0);
        MissingDeclarationFinding stored = MissingDeclarationFinding.create(missing,
                original.getMentioningOntologies(), Optional.of(owner.getOntologyID()));
        DeclarationReportOutline outline = DeclarationReportOutline.of(DeclarationReport.get(
                MissingDeclarationReport.get(Collections.singletonList(stored)),
                MisplacedDeclarationReport.get(Collections.emptyList())));
        SwingUtilities.invokeAndWait(() -> panel.setReport(DeclarationCheckReportPanel.rows(outline)));
        clickSelected(0);
        assertEquals(Optional.of(owner.getOntologyID()), prompts.suggestions.get(missing));
        assertEquals(1, prompts.choices);
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertEquals(1, prompts.errors.size());
    }

    @Test
    public void shouldResolveExactlyTheTypedSelectionAfterViewReorderingAndPreserveSortOnRepairRefresh() throws Exception {
        IRI twinIri = IRI.create("http://example.org/owner#Twin");
        OWLClass clazz = factory.getOWLClass(twinIri);
        OWLNamedIndividual individual = factory.getOWLNamedIndividual(twinIri);
        ontologies.addAxiom(root, factory.getOWLClassAssertionAxiom(clazz, individual));
        prompts.chosenTargets.put(clazz, owner);
        prompts.chosenTargets.put(individual, root);
        click("Rerun check");
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckTableModel report = (DeclarationCheckTableModel) table.getModel();
            for (int row = 0; row < report.getRowCount(); row++) {
                OWLEntity entity = report.row(row).entity;
                if (entity.equals(clazz) || entity.equals(individual)) {
                    int view = table.convertRowIndexToView(row);
                    table.addRowSelectionInterval(view, view);
                }
            }
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.getRowSorter().toggleSortOrder(ENTITY);
            assertEquals(2, table.getSelectedRowCount());
        });
        List<? extends RowSorter.SortKey> keys = table.getRowSorter().getSortKeys();
        click("Manually fix…");
        assertTrue(prompts.errors.toString(), prompts.errors.isEmpty());
        assertEquals(2, prompts.preview.getFindingCount());
        assertEquals(2, prompts.preview.getDestinations().size());
        assertEquals(owner, prompts.preview.getDestinations().get(clazz));
        assertEquals(root, prompts.preview.getDestinations().get(individual));
        assertTrue(owner.containsAxiom(factory.getOWLDeclarationAxiom(clazz)));
        assertTrue(root.containsAxiom(factory.getOWLDeclarationAxiom(individual)));
        assertTrue(root.getDeclarationAxioms(missing).isEmpty());
        assertTrue(owner.getDeclarationAxioms(misplaced).isEmpty());
        assertEquals(1, batches.size());
        assertEquals(2, batches.get(0).size());
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(keys, table.getRowSorter().getSortKeys());
            assertEquals(0, table.getSelectedRowCount());
            assertEquals(-1, table.getSelectionModel().getLeadSelectionIndex());
        });
    }

    @Test
    public void shouldKeepAllScopesCompleteAfterSortAndClearSelectionOnExplicitRefresh() throws Exception {
        prompts.approve = false;
        SwingUtilities.invokeAndWait(() -> {
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.setRowSelectionInterval(0, 0);
        });
        List<? extends RowSorter.SortKey> keys = table.getRowSorter().getSortKeys();
        resolveAll();
        assertEquals(2, prompts.preview.getFindingCount());
        assertTrue(prompts.preview.getDestinations().containsKey(missing));
        assertTrue(prompts.preview.getDestinations().containsKey(misplaced));
        acceptAll();
        assertEquals(2, prompts.preview.getFindingCount());
        assertEquals(root, prompts.preview.getDestinations().get(missing));
        assertEquals(owner, prompts.preview.getDestinations().get(misplaced));
        assertTrue(batches.isEmpty());
        click("Rerun check");
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(keys, table.getRowSorter().getSortKeys());
            assertEquals(0, table.getSelectedRowCount());
            assertEquals(-1, table.getSelectionModel().getLeadSelectionIndex());
        });
    }

    private DeclarationCheckTableModel.ReportData rows() {
        return DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(
                DeclarationChecker.forcingAllChecks().check(root)));
    }

    private static JTable findTable(java.awt.Container container) {
        for (java.awt.Component component : container.getComponents()) {
            if (component instanceof JTable) {
                return (JTable) component;
            }
            if (component instanceof java.awt.Container) {
                JTable result = findTable((java.awt.Container) component);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    @Test
    public void shouldResolveCurrentSelectionInsteadOfAnEarlierCursorOnlyRow() throws Exception {
        prompts.approve = false;
        selectRows(1);
        SwingUtilities.invokeAndWait(() -> {
            int view = table.convertRowIndexToView(0);
            table.setRowSelectionInterval(view, view);
            assertEquals(1, table.getSelectedRowCount());
            assertEquals(0, table.convertRowIndexToModel(table.getSelectedRow()));
            assertFalse(table.isRowSelected(table.convertRowIndexToView(1)));
        });
        click("Apply suggested fixes…");
        assertEquals(Collections.singletonMap(missing, root), prompts.preview.getDestinations());
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertTrue(batches.isEmpty());
        assertEquals(0, refreshes.get());
    }

    @Test
    public void shouldUseTheSameSelectedScopeForChoosingAndAcceptingDestinations() throws Exception {
        prompts.approve = false;
        selectRows(0);
        click("Manually fix…");
        assertEquals(Collections.singletonMap(missing, owner), prompts.preview.getDestinations());
        assertEquals(1, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        click("Apply suggested fixes…");
        assertEquals(Collections.singletonMap(missing, root), prompts.preview.getDestinations());
        assertEquals(1, prompts.choices);
        assertTrue(batches.isEmpty());
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(1, table.getSelectedRowCount());
        });
    }

    @Test
    public void shouldClearActualSelectionAndNeverRepairAFallbackScope() throws Exception {
        selectRows(0, 1);
        SwingUtilities.invokeAndWait(() -> {
            table.clearSelection();
            assertEquals(0, table.getSelectedRowCount());
            assertFalse(button("Apply suggested fixes…").isEnabled());
            assertFalse(button("Manually fix…").isEnabled());
            // Even invoking registered listeners directly must not repair all/first rows.
            for (String name : new String[]{"Apply suggested fixes…", "Manually fix…"}) {
                for (java.awt.event.ActionListener listener : button(name).getActionListeners()) {
                    listener.actionPerformed(new java.awt.event.ActionEvent(button(name), 0, name));
                }
            }
        });
        assertNull(prompts.preview);
        assertTrue(batches.isEmpty());
        assertTrue(prompts.errors.isEmpty());
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        selectRows(1);
        prompts.approve = false;
        click("Apply suggested fixes…");
        assertEquals(Collections.singletonMap(misplaced, owner), prompts.preview.getDestinations());
    }

    @Test
    public void shouldDisableBothResolutionActionsWhenNothingIsSelected() throws Exception {
        click("Apply suggested fixes…");
        click("Manually fix…");
        assertNull(prompts.preview);
        assertEquals(0, prompts.choices);
        assertEquals(0, prompts.misplacedChoices);
        assertTrue(batches.isEmpty());
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(button("Apply suggested fixes…").isEnabled());
            assertFalse(button("Manually fix…").isEnabled());
            assertTrue(button("Rerun check").isEnabled());
        });
    }

    private void selectRows(int... modelIndices) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            table.clearSelection();
            for (int row : modelIndices) {
                int view = table.convertRowIndexToView(row);
                table.addRowSelectionInterval(view, view);
            }
        });
    }

    private void resolveAll() throws Exception {
        SwingUtilities.invokeAndWait(table::selectAll);
        click("Manually fix…");
    }

    private void acceptAll() throws Exception {
        SwingUtilities.invokeAndWait(table::selectAll);
        click("Apply suggested fixes…");
    }

    private void clickSelected(int modelIndex) throws Exception {
        selectRows(modelIndex);
        click("Manually fix…");
    }

    private void click(String name) throws Exception {
        SwingUtilities.invokeAndWait(() -> button(name).doClick());
        awaitIdle();
    }

    private void awaitIdle() throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
        java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean(true);
        do {
            SwingUtilities.invokeAndWait(() -> busy.set(actions.isBusy()));
            if (!busy.get()) {
                return;
            }
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        fail("Background operation did not finish");
    }

    private JButton button(String name) {
        for (java.awt.Component component : actions.getToolbar().getComponents()) {
            if (component instanceof JButton && ((JButton) component).getText().equals(name)) {
                return (JButton) component;
            }
        }
        throw new AssertionError("Missing button: " + name);
    }

    private static final class Prompts implements DeclarationResolutionActions.Interaction {
        OWLOntology target;
        boolean approve = true;
        int choices;
        int cancelOnChoice;
        int misplacedChoices;
        int cancelOnMisplacedChoice;
        final Map<OWLEntity, OWLOntology> chosenTargets = new HashMap<>();
        final java.util.Set<OWLEntity> skipped = new java.util.HashSet<>();
        final Map<OWLEntity, Optional<OWLOntologyID>> suggestions = new HashMap<>();
        Runnable duringChoice = () -> { };
        Runnable duringMisplacedChoice = () -> { };
        Runnable duringConfirmation = () -> { };
        DeclarationResolutionPlanner.Plan preview;
        final List<String> errors = new ArrayList<>();
        final List<String> informationMessages = new ArrayList<>();

        @Override
        public DestinationChoice chooseMissingTarget(OWLEntity entity, List<OWLOntology> ontologies,
                                               Optional<OWLOntologyID> suggested, int index, int total) {
            assertTrue(SwingUtilities.isEventDispatchThread());
            choices++;
            assertEquals(choices, index);
            assertTrue(total >= index);
            suggestions.put(entity, suggested);
            duringChoice.run();
            return choiceFor(entity, choices == cancelOnChoice);
        }

        @Override
        public DestinationChoice chooseMisplacedTarget(OWLEntity entity, List<OWLOntology> ontologies,
                                                 Optional<OWLOntologyID> suggested, int index, int total) {
            assertTrue(SwingUtilities.isEventDispatchThread());
            misplacedChoices++;
            assertEquals(misplacedChoices, index);
            assertTrue(total >= index);
            suggestions.put(entity, suggested);
            duringMisplacedChoice.run();
            return choiceFor(entity, misplacedChoices == cancelOnMisplacedChoice);
        }

        private DestinationChoice choiceFor(OWLEntity entity, boolean cancelled) {
            if (cancelled) {
                return DestinationChoice.cancel();
            }
            if (skipped.contains(entity)) {
                return DestinationChoice.skip();
            }
            OWLOntology destination = chosenTargets.getOrDefault(entity, target);
            return destination == null ? DestinationChoice.cancel() : DestinationChoice.use(destination);
        }

        @Override
        public boolean confirm(DeclarationResolutionPlanner.Plan plan) {
            preview = plan;
            duringConfirmation.run();
            return approve;
        }

        @Override
        public void showInformation(String message) {
            assertTrue(SwingUtilities.isEventDispatchThread());
            informationMessages.add(message);
        }

        @Override
        public void showError(String message) {
            errors.add(message);
        }
    }
}
