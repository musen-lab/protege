package org.protege.editor.owl.ui.declaration;

import org.junit.Test;
import org.protege.editor.owl.model.declaration.*;
import org.protege.editor.owl.model.OWLWorkspace;
import org.protege.editor.owl.model.selection.OWLSelectionModel;
import org.mockito.InOrder;
import org.protege.editor.owl.model.declaration.detection.MissingDeclarationChecker;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import javax.swing.*;
import javax.swing.text.StyleConstants;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.Assert.*;
import static org.protege.editor.owl.ui.declaration.DeclarationCheckTableModel.*;
import static org.mockito.Mockito.*;
import static org.protege.editor.owl.model.declaration.DeclarationReportFixtures.report;

/** Exercises the actual Swing table, view/model mapping, lead details and refresh behavior. */
public class DeclarationCheckReportPanel_TestCase {

    @Test
    public void shouldPaintSeamlessSingleAndMultipleRowSelections() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(2, 1, 3)));
            JTable table = findAll(panel, JTable.class).get(0);
            assertFalse(table.getShowHorizontalLines());
            assertFalse(table.getShowVerticalLines());
            assertEquals(new Dimension(0, 0), table.getIntercellSpacing());
            assertEquals(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION, table.getSelectionModel().getSelectionMode());
            assertNotNull(table.getTableHeader().getUI());
            table.setSelectionBackground(new Color(31, 79, 127));
            table.setSize(1000, table.getRowHeight() * table.getRowCount());
            table.doLayout();
            for (int selectedCount : new int[]{1, 2}) {
                if (selectedCount == 1) {
                    table.setRowSelectionInterval(0, 0);
                } else {
                    table.setRowSelectionInterval(0, 1);
                }
                assertEquals(selectedCount, table.getSelectedRowCount());
                java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(
                        table.getWidth(), table.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = image.createGraphics();
                table.paint(graphics);
                graphics.dispose();
                for (int row = 0; row < selectedCount; row++) {
                    for (int column = 0; column < table.getColumnCount(); column++) {
                        Rectangle cell = table.getCellRect(row, column, true);
                        assertEquals(cell, table.getCellRect(row, column, false));
                        // Probe both sides of every column boundary and the bottom row seam,
                        // away from renderer text.
                        for (int x : new int[]{cell.x, cell.x + cell.width - 1}) {
                            assertEquals(table.getSelectionBackground().getRGB(),
                                    image.getRGB(x, cell.y + cell.height - 1));
                        }
                    }
                }
            }
        });
    }

    @Test
    public void shouldPresentFlatFindingsWithoutCountersAndRetainEmptyMessages() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(2, 1, 3)));
            JTable table = findAll(panel, JTable.class).get(0);
            assertEquals(6, table.getRowCount());
            assertEquals(5, table.getColumnCount());
            assertEquals("Issue", table.getColumnName(ISSUE));
            assertEquals("Entity", table.getColumnName(ENTITY));
            assertEquals("Entity type", table.getColumnName(ENTITY_TYPE));
            assertEquals(ENTITY + 1, ENTITY_TYPE);
            assertEquals(875, panel.getPreferredSize().width);
            assertEquals("Action", table.getColumnName(ACTION));
            assertEquals("Suggested destination", table.getColumnName(DESTINATION));
            assertFalse(labels(panel).contains("Entities that have missing declarations: 3"));
            assertFalse(labels(panel).contains("Entity declarations that are misplaced: 3"));
            for (int column = 0; column < table.getColumnCount(); column++) {
                assertFalse(table.isCellEditable(0, column));
            }
            assertFalse(table.isCellEditable(0, ENTITY));
            panel.setReport(DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(0, 0, 0))));
            assertEquals(0, table.getRowCount());
            assertTrue(labels(panel).contains("No missing entity declarations. No misplaced entity declarations."));
            assertEquals(0, table.getSelectedRowCount());
        });
    }

    @Test
    public void shouldSortThroughActualHeaderClicksAndRetainSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(1, 1, 1)));
            JTable table = findAll(panel, JTable.class).get(0);
            table.setSize(800, 350);
            table.getTableHeader().setSize(800, 24);
            table.setRowSelectionInterval(0, 0);
            int selectedModelRow = table.convertRowIndexToModel(0);
            for (int column : new int[]{ISSUE, ENTITY_TYPE, DESTINATION}) {
                Rectangle header = table.getTableHeader().getHeaderRect(column);
                for (SortOrder order : new SortOrder[]{SortOrder.ASCENDING, SortOrder.DESCENDING}) {
                    table.getTableHeader().dispatchEvent(new MouseEvent(table.getTableHeader(),
                            MouseEvent.MOUSE_CLICKED, 0, 0, header.x + 5, 10, 1, false, MouseEvent.BUTTON1));
                    RowSorter.SortKey key = table.getRowSorter().getSortKeys().get(0);
                    assertEquals(column, key.getColumn());
                    assertEquals(order, key.getSortOrder());
                    assertEquals(1, table.getSelectedRowCount());
                    assertEquals(selectedModelRow, table.convertRowIndexToModel(table.getSelectedRow()));
                }
            }
        });
    }

    @Test
    public void shouldKeepDisabledDetectionDistinctFromACleanExecutedCheck() throws Exception {
        DeclarationReportOutline outline = DeclarationReportOutline.of(DeclarationReport.get(
                MissingDeclarationReport.skipped(DeclarationCheckStatus.SKIPPED),
                MisplacedDeclarationReport.get(Collections.emptyList())));
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(outline);
            assertEquals(0, findAll(panel, JTable.class).get(0).getRowCount());
            assertTrue(labels(panel).contains("Missing declaration detection disabled. No misplaced entity declarations."));
            assertFalse(labels(panel).contains("No missing entity declarations. No misplaced entity declarations."));
        });
    }

    @Test
    public void shouldPresentRecordedPlacementAndAbsentSuggestionWithoutInferringAnOwner() {
        OWLOntologyID referring = id("http://example.org/referring");
        OWLOntologyID target = id("http://example.org/target");
        OWLClass entity = OWLManager.getOWLDataFactory().getOWLClass(IRI.create("urn:entity"));
        MissingDeclarationFinding finding = MissingDeclarationFinding.create(entity,
                Collections.singletonList(referring), Optional.of(target));
        DeclarationCheckTableModel.Row row = rows(Collections.singletonList(finding)).rows.get(0);
        assertSame(finding, row.finding);
        assertFalse(row.selectionMethod.isPresent()); // Do not guess a method for legacy snapshots.
        assertEquals("Suggested fix: Add the declaration axiom to http://example.org/target", row.detail);
        finding = MissingDeclarationFinding.create(entity, Collections.emptyList(), Optional.empty());
        row = rows(Collections.singletonList(finding)).rows.get(0);
        assertEquals("No unique suggested destination", row.destinationText);
        assertEquals("Suggested fix: (No unique location found; choose one when resolving)", row.detail);
        assertEquals("Add", row.action);
    }

    @Test
    public void shouldDescribeAnOwnershipBasedSuggestionWithoutCallingItTheCurrentOntologyDefault() throws Exception {
        OWLClass entity = OWLManager.getOWLDataFactory().getOWLClass(IRI.create("http://example.org/owner#X"));
        MissingDeclarationFinding finding = MissingDeclarationFinding.create(entity, Collections.emptyList(),
                Optional.of(id("http://example.org/owner")),
                Optional.of(MissingDeclarationFinding.PlacementMethod.OWNERSHIP_RULE));
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                    rows(Collections.singletonList(finding)));
            JTable table = findAll(panel, JTable.class).get(0);
            table.setRowSelectionInterval(0, 0);
            String text = findAll(panel, JTextPane.class).get(0).getText();
            assertTrue(text, text.contains("Ownership rules"));
            assertFalse(text, text.contains("current ontology"));
            assertFalse(((DeclarationCheckTableModel) table.getModel()).row(0).defaultDestination);
        });
    }

    @Test
    public void shouldPresentTheCheckedPlacementForAHeaderOnlyAnnotationProperty() throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        OWLOntology root = manager.createOntology(IRI.create("http://example.org/root"));
        OWLOntology module = manager.createOntology(IRI.create("http://example.org/module"));
        manager.applyChange(new AddImport(root, df.getOWLImportsDeclaration(module.getOntologyID().getOntologyIRI().get())));
        OWLAnnotationProperty note = df.getOWLAnnotationProperty(IRI.create("http://example.org/headerNote"));
        manager.applyChange(new AddOntologyAnnotation(module, df.getOWLAnnotation(note, df.getOWLLiteral("module"))));
        assertEquals("Suggested fix: Add the declaration axiom to http://example.org/module",
                rows(new MissingDeclarationChecker().check(root).getFindings()).rows.get(0).detail);
    }

    @Test
    public void shouldRetainTypedMultiSelectionAndItsSummaryAcrossEveryHeaderDirection() throws Exception {
        OWLDataFactory factory = OWLManager.getOWLDataFactory();
        IRI iri = IRI.create("urn:punned");
        List<MissingDeclarationFinding> findings = Arrays.asList(
                missing(factory.getOWLClass(IRI.create("urn:z")), Optional.empty()),
                missing(factory.getOWLClass(iri), Optional.of(id("urn:b"))),
                missing(factory.getOWLNamedIndividual(iri), Optional.of(id("urn:a"))));
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(), rows(findings));
            JTable table = findAll(panel, JTable.class).get(0);
            for (int modelRow : new int[]{1, 2}) {
                int view = table.convertRowIndexToView(modelRow);
                table.addRowSelectionInterval(view, view);
            }
            for (int column : new int[]{ISSUE, DESTINATION, ENTITY, ENTITY_TYPE, ACTION, DESTINATION}) {
                for (int direction = 0; direction < 2; direction++) {
                    table.getRowSorter().toggleSortOrder(column);
                    List<OWLEntity> selected = new ArrayList<>();
                    for (int viewRow : table.getSelectedRows()) {
                        selected.add(((DeclarationCheckTableModel) table.getModel()).row(table.convertRowIndexToModel(viewRow)).entity);
                    }
                    assertEquals(2, selected.size());
                    assertTrue(selected.contains(factory.getOWLClass(iri)));
                    assertTrue(selected.contains(factory.getOWLNamedIndividual(iri)));
                    String detail = findAll(panel, JTextPane.class).get(0).getText();
                    assertEquals("2 issues selected", detail);
                }
            }
            table.selectAll();
            assertEquals("3 issues selected", findAll(panel, JTextPane.class).get(0).getText());
        });
    }

    @Test
    public void shouldShowConciseDetailsForSingleRowsAndOnlyTheCountForMultipleRows() throws Exception {
        OWLDataFactory factory = OWLManager.getOWLDataFactory();
        MissingDeclarationFinding missing = MissingDeclarationFinding.create(
                factory.getOWLClass(IRI.create("urn:cheese")), Collections.emptyList(),
                Optional.of(id("http://example.org/cheeses.owl")),
                Optional.of(MissingDeclarationFinding.PlacementMethod.IMPORT_CLOSURE));
        MisplacedDeclarationFinding misplaced = MisplacedDeclarationFinding.create(
                factory.getOWLClass(IRI.create("urn:spice")), id("http://example.org/spices.owl"),
                Collections.singletonList(id("urn:source")), "misplaced.rule.use.namespace");
        DeclarationReportOutline outline = DeclarationReportOutline.of(DeclarationReport.get(
                MissingDeclarationReport.get(Collections.singletonList(missing)),
                MisplacedDeclarationReport.get(Collections.singletonList(misplaced))));
        SwingUtilities.invokeAndWait(() -> {
            Function<OWLEntity, String> names = entity -> entity.equals(missing.getEntity())
                    ? "Mozzarella topping" : "Chilli flakes topping";
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(
                    (list, entity, index, selected, focused) -> new JLabel(names.apply(entity)), names,
                    DeclarationCheckReportPanel.rows(outline));
            JTable table = findAll(panel, JTable.class).get(0);
            JTextPane details = findAll(panel, JTextPane.class).get(0);
            int missingView = table.convertRowIndexToView(0);
            int misplacedView = table.convertRowIndexToView(1);
            table.setRowSelectionInterval(missingView, missingView);
            assertEquals("Missing class declaration\nAdd a declaration for Mozzarella topping to cheeses.owl ontology."
                    + "\nThe suggestion was made using import-closure analysis because it provides the unique first mention of the entity in the import hierarchy.", details.getText());
            assertBoldText(details, "Missing class declaration", true);
            assertBoldText(details, "Add a declaration for ", false);
            assertBoldText(details, "Mozzarella topping", true);
            assertBoldText(details, " to ", false);
            assertBoldText(details, "cheeses.owl", true);
            assertBoldText(details, " ontology.", false);
            assertBoldText(details, "The suggestion was made using ", false);
            assertBoldText(details, "import-closure analysis", true);
            assertBoldText(details, " because it provides the unique first mention of the entity in the import hierarchy.", false);
            assertBoldText(details, ".", false, details.getText().length() - 1);
            table.setRowSelectionInterval(misplacedView, misplacedView);
            assertEquals("Misplaced class declaration\nMove the declaration for Chilli flakes topping to spices.owl ontology."
                    + "\nThe suggestion was made using IRI prefix matching because its IRI matches the entity’s IRI prefix.", details.getText());
            assertBoldText(details, "Misplaced class declaration", true);
            assertBoldText(details, "Move the declaration for ", false);
            assertBoldText(details, "Chilli flakes topping", true);
            assertBoldText(details, "spices.owl", true);
            assertBoldText(details, " ontology.", false);
            assertBoldText(details, "The suggestion was made using ", false);
            assertBoldText(details, "IRI prefix matching", true);
            assertBoldText(details, " because its IRI matches the entity’s IRI prefix.", false);
            table.setRowSelectionInterval(0, 1);
            assertEquals("2 issues selected", details.getText());
            assertBoldText(details, "2 issues selected", true);
            table.removeRowSelectionInterval(missingView, missingView);
            assertEquals("Misplaced class declaration\nMove the declaration for Chilli flakes topping to spices.owl ontology."
                    + "\nThe suggestion was made using IRI prefix matching because its IRI matches the entity’s IRI prefix.", details.getText());
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.getRowSorter().toggleSortOrder(DESTINATION);
            assertEquals("Misplaced class declaration\nMove the declaration for Chilli flakes topping to spices.owl ontology."
                    + "\nThe suggestion was made using IRI prefix matching because its IRI matches the entity’s IRI prefix.", details.getText());
            table.clearSelection();
            assertEquals("Select a finding to see its suggested fix.", details.getText());
            assertBoldText(details, details.getText(), false);
        });
    }

    @Test
    public void shouldExplainCurrentOntologyFallbackWithoutCallingItARule() throws Exception {
        OWLEntity entity = OWLManager.getOWLDataFactory().getOWLClass(IRI.create("urn:cheese"));
        List<OWLOntologyID> targets = Arrays.asList(id("http://example.org/pizza.owl"),
                new OWLOntologyID(), new OWLOntologyID(IRI.create("http://example.org/pizza.owl"),
                        IRI.create("http://example.org/pizza-v2.owl")));
        for (OWLOntologyID target : targets) {
            MissingDeclarationFinding finding = MissingDeclarationFinding.create(entity, Collections.emptyList(),
                    Optional.of(target), Optional.of(MissingDeclarationFinding.PlacementMethod.CURRENT_ONTOLOGY_DEFAULT));
            SwingUtilities.invokeAndWait(() -> {
                DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                        value -> "Mozzarella topping", rows(Collections.singletonList(finding)));
                JTable table = findAll(panel, JTable.class).get(0);
                table.setRowSelectionInterval(0, 0);
                JTextPane details = findAll(panel, JTextPane.class).get(0);
                String name = target.isAnonymous() ? OntologyIdFormat.format(target) : "pizza.owl";
                assertEquals("Missing class declaration\nAdd a declaration for Mozzarella topping to " + name
                        + " ontology.\nNo unique destination was found; suggesting the current ontology as the default.",
                        details.getText());
                assertBoldText(details, "Missing class declaration", true);
                assertBoldText(details, "Mozzarella topping", true);
                assertBoldText(details, name, true);
                assertBoldText(details, " ontology.", false);
                assertBoldText(details, "No unique destination was found; suggesting the ", false);
                assertBoldText(details, "current ontology", true);
                assertBoldText(details, " as the default.", false);
                assertEquals(Optional.of(target), ((DeclarationCheckTableModel) table.getModel()).row(0).destination);
            });
        }
    }

    @Test
    public void shouldShowImportClosureForAUniqueFirstMentionInTheCurrentOntology() throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        OWLOntology root = manager.createOntology(IRI.create("http://example.org/pizza.owl"));
        OWLClass entity = df.getOWLClass(IRI.create("urn:cheese"));
        manager.addAxiom(root, df.getOWLSubClassOfAxiom(entity, df.getOWLThing()));
        DeclarationCheckTableModel.ReportData report = rows(new MissingDeclarationChecker().check(root).getFindings());
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                    value -> "Mozzarella topping", report);
            findAll(panel, JTable.class).get(0).setRowSelectionInterval(0, 0);
            JTextPane details = findAll(panel, JTextPane.class).get(0);
            assertEquals("Missing class declaration\nAdd a declaration for Mozzarella topping to pizza.owl ontology."
                    + "\nThe suggestion was made using import-closure analysis because it provides the unique first mention of the entity in the import hierarchy.", details.getText());
            assertBoldText(details, "import-closure analysis", true);
            assertFalse(details.getText().contains("default"));
        });
    }

    @Test
    public void shouldShowRecordedOwnershipMethodsAsBoldLiteralText() throws Exception {
        String[] ids = {"misplaced.rule.use.first.mention", "misplaced.rule.use.obo.identifier",
                "misplaced.rule.use.namespace", "custom <b>& method"};
        String[] labels = {"import-closure analysis", "OBO ID matching", "IRI prefix matching", "custom <b>& method"};
        String[] reasons = {" because it provides the unique first mention of the entity in the import hierarchy.",
                " because the entity’s OBO ID prefix matches the ontology’s short name.",
                " because its IRI matches the entity’s IRI prefix.", "."};
        for (int i = 0; i < ids.length; i++) {
            String label = labels[i];
            String prefix = i < 3 ? "The suggestion was made using " : "Based on ";
            String reason = reasons[i];
            MisplacedDeclarationFinding finding = MisplacedDeclarationFinding.create(
                    OWLManager.getOWLDataFactory().getOWLClass(IRI.create("urn:spice")),
                    id("http://example.org/spices.owl"), Collections.singletonList(id("urn:source")), ids[i]);
            DeclarationReportOutline outline = DeclarationReportOutline.of(DeclarationReport.get(
                    MissingDeclarationReport.get(Collections.emptyList()),
                    MisplacedDeclarationReport.get(Collections.singletonList(finding))));
            SwingUtilities.invokeAndWait(() -> {
                DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                        value -> "Chilli flakes topping", DeclarationCheckReportPanel.rows(outline));
                findAll(panel, JTable.class).get(0).setRowSelectionInterval(0, 0);
                JTextPane details = findAll(panel, JTextPane.class).get(0);
                assertEquals("Misplaced class declaration\nMove the declaration for Chilli flakes topping to spices.owl ontology."
                        + "\n" + prefix + label + reason, details.getText());
                assertBoldText(details, prefix, false);
                assertBoldText(details, label, true);
                assertBoldText(details, reason, false, details.getText().length() - reason.length());
                assertBoldText(details, ".", false, details.getText().length() - 1);
            });
        }
    }

    @Test
    public void shouldStyleLiteralNamesWithoutInterpretingMarkupOrMatchingRepeatedWords() throws Exception {
        String name = "class <b>& cheeses.owl";
        MissingDeclarationFinding finding = missing(OWLManager.getOWLDataFactory().getOWLClass(
                IRI.create("urn:cheese")), Optional.of(id("http://example.org/cheeses.owl")));
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                    entity -> name, rows(Collections.singletonList(finding)));
            JTable table = findAll(panel, JTable.class).get(0);
            table.setRowSelectionInterval(0, 0);
            JTextPane details = findAll(panel, JTextPane.class).get(0);
            String prefix = "Missing class declaration\nAdd a declaration for ";
            assertEquals(prefix + name + " to cheeses.owl ontology.", details.getText());
            assertFalse(details.isEditable());
            assertBoldText(details, name, true, prefix.length());
            assertBoldText(details, " to ", false, prefix.length() + name.length());
            assertBoldText(details, "cheeses.owl", true, prefix.length() + name.length() + 4);
            assertBoldText(details, ".", false, details.getText().length() - 1);
        });
    }

    @Test
    public void shouldShowEntityTypeAndAnExplicitDestinationChoiceWhenNoSuggestionExists() throws Exception {
        MissingDeclarationFinding finding = missing(OWLManager.getOWLDataFactory().getOWLAnnotationProperty(
                IRI.create("urn:note")), Optional.empty());
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                    rows(Collections.singletonList(finding)));
            JTable table = findAll(panel, JTable.class).get(0);
            table.setRowSelectionInterval(0, 0);
            assertEquals("Missing annotation property declaration\nAdd a declaration for "
                    + finding.getEntity().getIRI().getShortForm() + "; choose a destination when resolving.",
                    findAll(panel, JTextPane.class).get(0).getText());
        });
    }

    @Test
    public void shouldPreserveSortButClearSelectionAndLeadDetailsOnNewReport() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(1, 1, 1)));
            JTable table = findAll(panel, JTable.class).get(0);
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.getRowSorter().toggleSortOrder(DESTINATION);
            List<? extends RowSorter.SortKey> keys = table.getRowSorter().getSortKeys();
            table.setRowSelectionInterval(0, 1);
            panel.setReport(DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(0, 1, 1))));
            assertEquals(keys, table.getRowSorter().getSortKeys());
            assertEquals(0, table.getSelectedRowCount());
            assertEquals(-1, table.getSelectionModel().getLeadSelectionIndex());
            assertTrue(findAll(panel, JTextPane.class).get(0).getText().startsWith("Select a finding"));
            table.setRowSelectionInterval(table.getRowCount() - 1, table.getRowCount() - 1);
            panel.setReport(DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(0, 0, 0))));
            assertEquals(0, table.getRowCount());
            assertEquals(0, table.getSelectedRowCount());
            assertEquals(keys, table.getRowSorter().getSortKeys());
            assertEquals("Select a finding to see its suggested fix.", findAll(panel, JTextPane.class).get(0).getText());
        });
    }

    @Test
    public void shouldKeepConciseDetailsWithFullLongIrisAndRuleHintsAvailableInTooltips() throws Exception {
        String longIri = "http://example.org/" + String.join("", Collections.nCopies(100, "long-module-name"));
        MisplacedDeclarationFinding finding = MisplacedDeclarationFinding.create(
                OWLManager.getOWLDataFactory().getOWLClass(IRI.create("urn:entity")), id(longIri),
                Collections.singletonList(id("urn:source")), "test-rule");
        DeclarationReportOutline outline = DeclarationReportOutline.of(DeclarationReport.get(
                MissingDeclarationReport.get(Collections.emptyList()),
                MisplacedDeclarationReport.get(Collections.singletonList(finding))));
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(outline);
            JTable table = findAll(panel, JTable.class).get(0);
            table.setRowSelectionInterval(0, 0);
            String text = findAll(panel, JTextPane.class).get(0).getText();
            assertEquals("Misplaced class declaration\nMove the declaration for "
                    + finding.getEntity().getIRI().getShortForm() + " to "
                    + longIri.substring(longIri.lastIndexOf('/') + 1) + " ontology.\nBased on test-rule.", text);
            Rectangle cell = table.getCellRect(0, ACTION, false);
            String tooltip = table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0,
                    cell.x + 1, cell.y + 1, 0, false));
            assertTrue(tooltip.contains(longIri));
            assertTrue(tooltip.contains("(based on: test-rule)"));
            Rectangle entityCell = table.getCellRect(0, ENTITY, false);
            assertEquals("urn:entity", table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0,
                    entityCell.x + 1, entityCell.y + 1, 0, false)));
        });
    }

    @Test
    public void shouldSuppressIssueAndDestinationTooltipsEvenAfterColumnReordering() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(1, 0, 1)));
            JTable table = findAll(panel, JTable.class).get(0);
            table.getTableHeader().setSize(table.getWidth(), 24);
            for (int pass = 0; pass < 2; pass++) {
                for (int column : new int[]{ISSUE, DESTINATION, ENTITY, ENTITY_TYPE, ACTION}) {
                    int view = table.convertColumnIndexToView(column);
                    Rectangle cell = table.getCellRect(0, view, false);
                    String body = table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0,
                            cell.x + 1, cell.y + 1, 0, false));
                    Rectangle header = table.getTableHeader().getHeaderRect(view);
                    String heading = table.getTableHeader().getToolTipText(new MouseEvent(table.getTableHeader(),
                            MouseEvent.MOUSE_MOVED, 0, 0, header.x + 1, 5, 0, false));
                    if (column == ENTITY || column == ACTION) {
                        assertNotNull(body);
                        assertNotNull(heading);
                    } else {
                        assertNull(body);
                        if (column == ENTITY_TYPE) {
                            assertEquals("Sort by entity type, then full entity IRI.", heading);
                        } else {
                            assertNull(heading);
                        }
                    }
                }
                table.moveColumn(table.convertColumnIndexToView(ISSUE), 3);
                table.moveColumn(table.convertColumnIndexToView(DESTINATION), 0);
            }
        });
    }

    @Test
    public void shouldReuseTheEntityRendererAndRestoreSelectionColors() throws Exception {
        Icon icon = UIManager.getIcon("OptionPane.informationIcon");
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(
                    (list, entity, index, selected, focused) -> new JLabel("rendered label", icon, SwingConstants.LEADING),
                    DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(report(1, 0, 1))));
            JTable table = findAll(panel, JTable.class).get(0);
            table.setSelectionBackground(Color.BLUE);
            table.setSelectionForeground(Color.WHITE);
            for (boolean selected : new boolean[]{true, false, true}) {
                Component component = table.getCellRenderer(0, ENTITY).getTableCellRendererComponent(
                        table, table.getValueAt(0, ENTITY), selected, false, 0, ENTITY);
                assertEquals("rendered label", ((JLabel) component).getText());
                assertSame(icon, ((JLabel) component).getIcon());
                assertEquals(selected ? Color.BLUE : table.getBackground(), component.getBackground());
                assertEquals(selected ? Color.WHITE : table.getForeground(), component.getForeground());
            }
        });
    }

    @Test(timeout = 30_000)
    public void shouldPresentTenThousandRecordedPlacementsInALargeClosure() throws Exception {
        // Retain the existing scale fixture; no additional large ontology dataset is introduced.
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        OWLOntology root = manager.createOntology(IRI.create("http://example.org/scale/root"));
        List<OWLOntology> members = new ArrayList<>();
        for (int o = 0; o < 20; o++) {
            IRI memberIri = IRI.create("http://example.org/scale/o" + o);
            members.add(manager.createOntology(memberIri));
            manager.applyChange(new AddImport(root, df.getOWLImportsDeclaration(memberIri)));
        }
        for (int i = 0; i < 100_000; i++) {
            OWLClass term = df.getOWLClass(IRI.create("http://example.org/scale#C" + i));
            manager.addAxiom(members.get(i % members.size()), i % 10 == 0
                    ? df.getOWLSubClassOfAxiom(term, df.getOWLThing()) : df.getOWLDeclarationAxiom(term));
        }
        DeclarationCheckTableModel.ReportData data = rows(new MissingDeclarationChecker().check(root).getFindings());
        assertEquals(10_000, data.rows.size());
        for (DeclarationCheckTableModel.Row row : data.rows) {
            String iri = row.entityIri;
            int term = Integer.parseInt(iri.substring(iri.lastIndexOf("#C") + 2));
            assertEquals("http://example.org/scale/o" + term % members.size(), row.destinationText);
        }
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(), data);
            JTable table = findAll(panel, JTable.class).get(0);
            table.getRowSorter().toggleSortOrder(DESTINATION);
            table.getRowSorter().toggleSortOrder(DESTINATION);
            assertEquals(10_000, table.getRowCount());
            assertEquals(0, table.getSelectedRowCount());
            java.util.concurrent.atomic.AtomicInteger modelEvents = new java.util.concurrent.atomic.AtomicInteger();
            table.getModel().addTableModelListener(event -> modelEvents.incrementAndGet());
            table.selectAll();
            table.getRowSorter().toggleSortOrder(ENTITY);
            assertEquals(10_000, table.getSelectedRowCount());
            assertEquals("10000 issues selected", findAll(panel, JTextPane.class).get(0).getText());
            table.clearSelection();
            assertEquals(0, table.getSelectedRowCount());
            assertEquals(0, modelEvents.get());
        });
    }

    @Test
    public void shouldNavigateToTheDoubleClickedFindingAfterSortingRatherThanTheSelectedRow() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(1, 0, 1)));
            OWLWorkspace workspace = mock(OWLWorkspace.class);
            OWLSelectionModel selection = mock(OWLSelectionModel.class);
            when(workspace.getOWLSelectionModel()).thenReturn(selection);
            panel.installEntityNavigation(workspace);
            JTable table = findAll(panel, JTable.class).get(0);
            table.setSize(1000, 300);
            DeclarationCheckTableModel model = (DeclarationCheckTableModel) table.getModel();
            OWLEntity target = model.row(0).entity;
            int other = table.convertRowIndexToView(1);
            table.setRowSelectionInterval(other, other);
            InOrder order = inOrder(workspace, selection);
            for (int column : new int[]{ISSUE, ENTITY, ENTITY_TYPE, ACTION, DESTINATION}) {
                for (int direction = 0; direction < 2; direction++) {
                    table.getRowSorter().toggleSortOrder(column);
                    assertEquals(1, table.convertRowIndexToModel(table.getSelectedRow()));
                    clickRow(table, table.convertRowIndexToView(0), 2, MouseEvent.BUTTON1);
                    order.verify(workspace).getOWLSelectionModel();
                    order.verify(selection).setSelectedEntity(target);
                    order.verify(workspace).displayOWLEntity(target);
                }
            }
            verify(selection, times(10)).setSelectedEntity(target);
            assertEquals(2, table.getRowCount());
        });
    }

    @Test
    public void shouldPreserveTypedEntityIdentityDuringDoubleClickNavigation() throws Exception {
        IRI iri = IRI.create("urn:punned");
        OWLClass clazz = OWLManager.getOWLDataFactory().getOWLClass(iri);
        OWLNamedIndividual individual = OWLManager.getOWLDataFactory().getOWLNamedIndividual(iri);
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = new DeclarationCheckReportPanel(new DefaultListCellRenderer(),
                    rows(Arrays.asList(missing(clazz, Optional.empty()), missing(individual, Optional.empty()))));
            OWLWorkspace workspace = mock(OWLWorkspace.class);
            OWLSelectionModel selection = mock(OWLSelectionModel.class);
            when(workspace.getOWLSelectionModel()).thenReturn(selection);
            panel.installEntityNavigation(workspace);
            JTable table = findAll(panel, JTable.class).get(0);
            table.setSize(1000, 300);
            clickRow(table, table.convertRowIndexToView(0), 2, MouseEvent.BUTTON1);
            clickRow(table, table.convertRowIndexToView(1), 2, MouseEvent.BUTTON1);
            InOrder order = inOrder(workspace, selection);
            order.verify(workspace).getOWLSelectionModel();
            order.verify(selection).setSelectedEntity(clazz);
            order.verify(workspace).displayOWLEntity(clazz);
            order.verify(workspace).getOWLSelectionModel();
            order.verify(selection).setSelectedEntity(individual);
            order.verify(workspace).displayOWLEntity(individual);
        });
    }

    @Test
    public void shouldIgnoreSingleRightHeaderAndEmptyAreaClicksForNavigation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(1, 0, 1)));
            OWLWorkspace workspace = mock(OWLWorkspace.class);
            OWLSelectionModel selection = mock(OWLSelectionModel.class);
            when(workspace.getOWLSelectionModel()).thenReturn(selection);
            panel.installEntityNavigation(workspace);
            JTable table = findAll(panel, JTable.class).get(0);
            table.setSize(1000, 300);
            clickRow(table, 0, 1, MouseEvent.BUTTON1);
            clickRow(table, 0, 2, MouseEvent.BUTTON3);
            table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0,
                    5, table.getRowCount() * table.getRowHeight() + 5, 2, false, MouseEvent.BUTTON1));
            table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0,
                    table.getWidth() + 5, 5, 2, false, MouseEvent.BUTTON1));
            table.getTableHeader().setSize(1000, 24);
            table.getTableHeader().dispatchEvent(new MouseEvent(table.getTableHeader(), MouseEvent.MOUSE_CLICKED,
                    0, 0, 5, 5, 2, false, MouseEvent.BUTTON1));
            verify(selection, never()).setSelectedEntity(any());
            verify(workspace, never()).displayOWLEntity(any());
        });
    }

    @Test
    public void shouldNavigateUsingTheRefreshedReportData() throws Exception {
        OWLClass replacement = OWLManager.getOWLDataFactory().getOWLClass(IRI.create("urn:replacement"));
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(1, 0, 1)));
            OWLWorkspace workspace = mock(OWLWorkspace.class);
            OWLSelectionModel selection = mock(OWLSelectionModel.class);
            when(workspace.getOWLSelectionModel()).thenReturn(selection);
            panel.installEntityNavigation(workspace);
            panel.setReport(rows(Collections.singletonList(missing(replacement, Optional.empty()))));
            JTable table = findAll(panel, JTable.class).get(0);
            table.setSize(1000, 300);
            clickRow(table, 0, 2, MouseEvent.BUTTON1);
            verify(selection).setSelectedEntity(replacement);
            verify(workspace).displayOWLEntity(replacement);
        });
    }

    @Test
    public void shouldNotNavigateWhileTheResultsTableIsDisabled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DeclarationCheckReportPanel panel = panel(DeclarationReportOutline.of(report(1, 0, 1)));
            OWLWorkspace workspace = mock(OWLWorkspace.class);
            OWLSelectionModel selection = mock(OWLSelectionModel.class);
            when(workspace.getOWLSelectionModel()).thenReturn(selection);
            panel.installEntityNavigation(workspace);
            JTable table = findAll(panel, JTable.class).get(0);
            table.setSize(1000, 300);
            table.setEnabled(false);
            clickRow(table, 0, 2, MouseEvent.BUTTON1);
            verify(selection, never()).setSelectedEntity(any());
            verify(workspace, never()).displayOWLEntity(any());
            table.setEnabled(true);
            OWLEntity target = ((DeclarationCheckTableModel) table.getModel()).row(
                    table.convertRowIndexToModel(0)).entity;
            clickRow(table, 0, 2, MouseEvent.BUTTON1);
            verify(selection).setSelectedEntity(target);
            verify(workspace).displayOWLEntity(target);
        });
    }

    private static void clickRow(JTable table, int viewRow, int count, int button) {
        Rectangle cell = table.getCellRect(viewRow, ENTITY, false);
        table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0,
                cell.x + 1, cell.y + 1, count, false, button));
    }

    private static void assertBoldText(JTextPane pane, String text, boolean bold) {
        assertBoldText(pane, text, bold, pane.getText().indexOf(text));
    }

    private static void assertBoldText(JTextPane pane, String text, boolean bold, int start) {
        assertTrue("Missing detail text: " + text, start >= 0);
        assertEquals(text, pane.getText().substring(start, start + text.length()));
        for (int index = start; index < start + text.length(); index++) {
            assertEquals("Bold style at character " + index, bold,
                    StyleConstants.isBold(pane.getStyledDocument().getCharacterElement(index).getAttributes()));
        }
    }

    private static OWLOntologyID id(String iri) {
        return new OWLOntologyID(IRI.create(iri));
    }

    private static MissingDeclarationFinding missing(OWLEntity entity, Optional<OWLOntologyID> destination) {
        return MissingDeclarationFinding.create(entity, Collections.emptyList(), destination);
    }

    private static DeclarationCheckTableModel.ReportData rows(List<MissingDeclarationFinding> findings) {
        return DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(DeclarationReport.get(
                MissingDeclarationReport.get(findings), MisplacedDeclarationReport.get(Collections.emptyList()))));
    }

    private static DeclarationCheckReportPanel panel(DeclarationReportOutline outline) {
        return new DeclarationCheckReportPanel(new DefaultListCellRenderer(), DeclarationCheckReportPanel.rows(outline));
    }

    private static List<String> labels(Component root) {
        List<String> texts = new ArrayList<>();
        findAll(root, JLabel.class).forEach(label -> texts.add(label.getText()));
        return texts;
    }

    private static <T extends Component> List<T> findAll(Component root, Class<T> type) {
        List<T> found = new ArrayList<>();
        if (type.isInstance(root)) {
            found.add(type.cast(root));
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                found.addAll(findAll(child, type));
            }
        }
        return found;
    }
}
