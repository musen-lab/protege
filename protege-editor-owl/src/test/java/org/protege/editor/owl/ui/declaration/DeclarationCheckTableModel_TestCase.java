package org.protege.editor.owl.ui.declaration;

import org.junit.Test;
import org.protege.editor.owl.model.declaration.*;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import javax.swing.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.protege.editor.owl.ui.declaration.DeclarationCheckTableModel.*;

/** Tests executable view ordering, including DefaultRowSorter's descending inversion. */
public class DeclarationCheckTableModel_TestCase {
    private final OWLDataFactory factory = OWLManager.getOWLDataFactory();
    private final OWLOntologyID a = new OWLOntologyID(IRI.create("urn:a"));
    private final OWLOntologyID b = new OWLOntologyID(IRI.create("urn:b"));

    @Test
    public void shouldSortByDestinationAcrossAddAndMoveWithoutUsingSuggestionSentences() throws Exception {
        DeclarationCheckTableModel model = model(Arrays.asList(missing("urn:z", a), missing("urn:a", b), missing("urn:none", null)),
                Collections.singletonList(misplaced("urn:move", a)));
        assertEquals("Missing", model.getValueAt(0, ISSUE));
        assertEquals(factory.getOWLClass(IRI.create("urn:z")), model.getValueAt(0, ENTITY));
        assertEquals("Class", model.getValueAt(0, ENTITY_TYPE));
        assertEquals(String.class, model.getColumnClass(ENTITY_TYPE));
        assertEquals("Add", model.getValueAt(0, ACTION));
        assertEquals("urn:a", model.getValueAt(0, DESTINATION));
        SwingUtilities.invokeAndWait(() -> {
            JTable table = table(model);
            sort(table, DESTINATION, SortOrder.ASCENDING);
            assertEquals(Arrays.asList("urn:z", "urn:move", "urn:a", "urn:none"), iris(table));
            sort(table, DESTINATION, SortOrder.DESCENDING);
            assertEquals(Arrays.asList("urn:a", "urn:z", "urn:move", "urn:none"), iris(table));
            // Same destination still has Add before Move in descending destination order.
            assertEquals("Add", row(table, 1).action);
            assertEquals("Move", row(table, 2).action);
        });
    }

    @Test
    public void shouldDistinguishFullVersionAndAnonymousIdentitiesAndKeepAbsentLast() throws Exception {
        OWLOntologyID version1 = new OWLOntologyID(IRI.create("urn:a"), IRI.create("urn:v1"));
        OWLOntologyID version2 = new OWLOntologyID(IRI.create("urn:a"), IRI.create("urn:v2"));
        OWLOntologyID anonymous1 = new OWLOntologyID();
        OWLOntologyID anonymous2 = new OWLOntologyID();
        DeclarationCheckTableModel model = model(Arrays.asList(
                missing("urn:absent", null), missing("urn:v2", version2), missing("urn:b", b),
                missing("urn:anon1", anonymous1), missing("urn:v1", version1),
                missing("urn:anon2", anonymous2), missing("urn:unversioned", a)), Collections.emptyList());
        SwingUtilities.invokeAndWait(() -> {
            JTable table = table(model);
            sort(table, DESTINATION, SortOrder.ASCENDING);
            assertEquals(Arrays.asList("urn:unversioned", "urn:v1", "urn:v2", "urn:b"), iris(table).subList(0, 4));
            List<String> anonymousIds = Arrays.asList(anonymous1.toString(), anonymous2.toString());
            List<String> sortedIds = new ArrayList<>(anonymousIds);
            Collections.sort(sortedIds);
            assertEquals(sortedIds, Arrays.asList(row(table, 4).destination.get().toString(), row(table, 5).destination.get().toString()));
            assertEquals("urn:absent", row(table, 6).entityIri);
            sort(table, DESTINATION, SortOrder.DESCENDING);
            assertEquals(sortedIds.get(1), row(table, 0).destination.get().toString());
            assertEquals(sortedIds.get(0), row(table, 1).destination.get().toString());
            assertEquals(Arrays.asList("urn:b", "urn:v2", "urn:v1", "urn:unversioned", "urn:absent"), iris(table).subList(2, 7));
        });
    }

    @Test
    public void shouldUseEntityTypeAndStableOrdinalTiesInEitherPrimaryDirection() throws Exception {
        IRI punned = IRI.create("urn:twin");
        MissingDeclarationFinding individual = MissingDeclarationFinding.create(factory.getOWLNamedIndividual(punned),
                Collections.emptyList(), Optional.of(a));
        MissingDeclarationFinding clazz = missing("urn:twin", a);
        DeclarationCheckTableModel model = model(Arrays.asList(individual, clazz, clazz, missing("urn:other", a)), Collections.emptyList());
        SwingUtilities.invokeAndWait(() -> {
            JTable table = table(model);
            for (int column : new int[]{ISSUE, ENTITY, ACTION, DESTINATION}) {
                for (SortOrder order : new SortOrder[]{SortOrder.ASCENDING, SortOrder.DESCENDING}) {
                    sort(table, column, order);
                    List<DeclarationCheckTableModel.Row> twins = new ArrayList<>();
                    for (int i = 0; i < table.getRowCount(); i++) {
                        if (row(table, i).entityIri.equals("urn:twin")) {
                            twins.add(row(table, i));
                        }
                    }
                    assertEquals("Class", twins.get(0).entityType);
                    assertEquals(1, twins.get(0).ordinal);
                    assertEquals(2, twins.get(1).ordinal);
                    assertEquals("NamedIndividual", twins.get(2).entityType);
                }
            }
        });
    }

    @Test
    public void shouldSortEveryEntityTypeInBothDirectionsWithStableEntityTies() throws Exception {
        IRI shared = IRI.create("urn:a");
        List<OWLEntity> entities = Arrays.asList(factory.getOWLNamedIndividual(shared),
                factory.getOWLClass(IRI.create("urn:z")), factory.getOWLObjectProperty(IRI.create("urn:c")),
                factory.getOWLAnnotationProperty(IRI.create("urn:b")), factory.getOWLDataProperty(IRI.create("urn:d")),
                factory.getOWLDatatype(IRI.create("urn:e")), factory.getOWLClass(shared), factory.getOWLClass(shared));
        List<MissingDeclarationFinding> findings = entities.stream()
                .map(entity -> MissingDeclarationFinding.create(entity, Collections.emptyList(), Optional.of(a)))
                .collect(Collectors.toList());
        DeclarationCheckTableModel model = model(findings, Collections.emptyList());
        for (int i = 0; i < entities.size(); i++) {
            assertEquals(entities.get(i).getEntityType().getPrintName(), model.getValueAt(i, ENTITY_TYPE));
        }
        SwingUtilities.invokeAndWait(() -> {
            JTable table = table(model);
            assertTrue(((DeclarationCheckTableModel.Sorter) table.getRowSorter()).isSortable(ENTITY_TYPE));
            table.getRowSorter().toggleSortOrder(ENTITY_TYPE);
            assertEquals(SortOrder.ASCENDING, table.getRowSorter().getSortKeys().get(0).getSortOrder());
            assertEquals(Arrays.asList("AnnotationProperty", "Class", "Class", "Class", "DataProperty",
                    "Datatype", "NamedIndividual", "ObjectProperty"), types(table));
            assertEquals(Arrays.asList("urn:b", "urn:a", "urn:a", "urn:z", "urn:d", "urn:e", "urn:a", "urn:c"), iris(table));
            assertEquals(6, row(table, 1).ordinal);
            assertEquals(7, row(table, 2).ordinal);
            table.getRowSorter().toggleSortOrder(ENTITY_TYPE);
            assertEquals(SortOrder.DESCENDING, table.getRowSorter().getSortKeys().get(0).getSortOrder());
            assertEquals(Arrays.asList("ObjectProperty", "NamedIndividual", "Datatype", "DataProperty",
                    "Class", "Class", "Class", "AnnotationProperty"), types(table));
            assertEquals(Arrays.asList("urn:c", "urn:a", "urn:e", "urn:d", "urn:a", "urn:a", "urn:z", "urn:b"), iris(table));
            assertEquals(6, row(table, 4).ordinal);
            assertEquals(7, row(table, 5).ordinal);
        });
    }

    @Test
    public void shouldSortActionPrimarilyWithDeterministicDestinationAndEntityTies() throws Exception {
        DeclarationCheckTableModel model = model(Arrays.asList(missing("urn:z", a), missing("urn:a", b), missing("urn:none", null)),
                Arrays.asList(misplaced("urn:move-b", b), misplaced("urn:move-a", a)));
        SwingUtilities.invokeAndWait(() -> {
            JTable table = table(model);
            sort(table, ACTION, SortOrder.ASCENDING);
            assertEquals(Arrays.asList("urn:z", "urn:a", "urn:none", "urn:move-a", "urn:move-b"), iris(table));
            sort(table, ACTION, SortOrder.DESCENDING);
            assertEquals(Arrays.asList("urn:move-a", "urn:move-b", "urn:z", "urn:a", "urn:none"), iris(table));
        });
    }

    @Test
    public void shouldToggleIssueOrderingWithStableEntityTies() throws Exception {
        DeclarationCheckTableModel model = model(Arrays.asList(missing("urn:z", a), missing("urn:a", b)),
                Arrays.asList(misplaced("urn:move-z", a), misplaced("urn:move-a", b)));
        SwingUtilities.invokeAndWait(() -> {
            JTable table = table(model);
            assertTrue(((DeclarationCheckTableModel.Sorter) table.getRowSorter()).isSortable(ISSUE));
            table.getRowSorter().toggleSortOrder(ISSUE);
            assertEquals(SortOrder.ASCENDING, table.getRowSorter().getSortKeys().get(0).getSortOrder());
            assertEquals(Arrays.asList("urn:move-a", "urn:move-z", "urn:a", "urn:z"), iris(table));
            table.getRowSorter().toggleSortOrder(ISSUE);
            assertEquals(SortOrder.DESCENDING, table.getRowSorter().getSortKeys().get(0).getSortOrder());
            assertEquals(Arrays.asList("urn:a", "urn:z", "urn:move-a", "urn:move-z"), iris(table));
        });
    }

    private MissingDeclarationFinding missing(String iri, OWLOntologyID target) {
        return MissingDeclarationFinding.create(factory.getOWLClass(IRI.create(iri)), Collections.emptyList(), Optional.ofNullable(target));
    }

    private MisplacedDeclarationFinding misplaced(String iri, OWLOntologyID target) {
        return MisplacedDeclarationFinding.create(factory.getOWLClass(IRI.create(iri)), target,
                Collections.singletonList(b), "test-rule");
    }

    private DeclarationCheckTableModel model(List<MissingDeclarationFinding> missing, List<MisplacedDeclarationFinding> misplaced) {
        return new DeclarationCheckTableModel(DeclarationCheckReportPanel.rows(DeclarationReportOutline.of(DeclarationReport.get(
                MissingDeclarationReport.get(missing), MisplacedDeclarationReport.get(misplaced)))));
    }

    private JTable table(DeclarationCheckTableModel model) {
        JTable table = new JTable(model);
        table.setRowSorter(new DeclarationCheckTableModel.Sorter(model));
        return table;
    }

    private void sort(JTable table, int column, SortOrder order) {
        table.getRowSorter().setSortKeys(Collections.singletonList(new RowSorter.SortKey(column, order)));
    }

    private DeclarationCheckTableModel.Row row(JTable table, int viewRow) {
        return ((DeclarationCheckTableModel) table.getModel()).row(table.convertRowIndexToModel(viewRow));
    }

    private List<String> types(JTable table) {
        List<String> types = new ArrayList<>();
        for (int i = 0; i < table.getRowCount(); i++) {
            types.add(row(table, i).entityType);
        }
        return types;
    }

    private List<String> iris(JTable table) {
        List<DeclarationCheckTableModel.Row> rows = new ArrayList<>();
        for (int i = 0; i < table.getRowCount(); i++) {
            rows.add(row(table, i));
        }
        return rows.stream().map(row -> row.entityIri).collect(Collectors.toList());
    }
}
