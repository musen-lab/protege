package org.protege.editor.owl.ui.declaration;

import org.protege.editor.owl.model.declaration.MisplacedDeclarationFinding;
import org.protege.editor.owl.model.declaration.MissingDeclarationFinding;
import org.protege.editor.owl.model.declaration.OntologyIdFormat;
import org.protege.editor.owl.model.declaration.reporting.DeclarationReportOutline;
import org.semanticweb.owlapi.model.OWLEntity;
import org.semanticweb.owlapi.model.OWLOntologyID;

import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.event.TableModelEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Presentation snapshot for the Tools report. Keys are read once, never from live ontologies. */
final class DeclarationCheckTableModel extends AbstractTableModel {

    static final int CHECKED = 0;
    static final int ISSUE = 1;
    static final int ENTITY = 2;
    static final int ACTION = 3;
    static final int DESTINATION = 4;

    private static final String[] COLUMNS = {"Select", "Issue", "Entity", "Action", "Suggested destination"};

    private ReportData report;
    private final BitSet checked = new BitSet();

    DeclarationCheckTableModel(ReportData report) {
        this.report = report;
    }

    void setReport(ReportData report) {
        this.report = report;
        checked.clear();
        fireTableDataChanged();
    }

    Row row(int index) {
        return report.rows.get(index);
    }

    @Override
    public int getRowCount() {
        return report.rows.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Class<?> getColumnClass(int column) {
        return column == CHECKED ? Boolean.class : column == ENTITY ? OWLEntity.class : String.class;
    }

    @Override
    public Object getValueAt(int index, int column) {
        Row row = row(index);
        switch (column) {
            case CHECKED:
                return isChecked(index);
            case ISSUE:
                return row.issue;
            case ENTITY:
                return row.entity;
            case ACTION:
                return row.action;
            case DESTINATION:
                return row.destinationText;
            default:
                throw new IndexOutOfBoundsException("Unknown report column: " + column);
        }
    }

    @Override
    public boolean isCellEditable(int row, int column) {
        return column == CHECKED;
    }

    @Override
    public void setValueAt(Object value, int row, int column) {
        if (column == CHECKED && value instanceof Boolean && checked.get(row) != (Boolean) value) {
            checked.set(row, (Boolean) value);
            fireTableCellUpdated(row, CHECKED);
        }
    }

    boolean isChecked(int row) {
        return checked.get(row);
    }

    int getCheckedRowCount() {
        return checked.cardinality();
    }

    /** One notification per gesture segment, rather than a selection rebuild for every row. */
    void setCheckedRows(int[] rows, boolean value) {
        int first = getRowCount();
        int last = -1;
        for (int row : rows) {
            if (checked.get(row) != value) {
                checked.set(row, value);
                first = Math.min(first, row);
                last = Math.max(last, row);
            }
        }
        if (last >= 0) {
            fireTableChanged(new TableModelEvent(this, first, last, CHECKED));
        }
    }

    void setAllChecked(boolean value) {
        if (getRowCount() > 0) {
            checked.set(0, getRowCount(), value);
            fireTableChanged(new TableModelEvent(this, 0, getRowCount() - 1, CHECKED));
        }
    }

    /** Constructed off the EDT together with the check, including all formatted detail strings. */
    static final class ReportData {
        final List<Row> rows;
        final String emptyMessage;

        private ReportData(DeclarationReportOutline outline) {
            List<Row> findings = new ArrayList<>();
            outline.getMissing().forEach(finding -> findings.add(new Row(finding, findings.size())));
            outline.getMisplaced().forEach(finding -> findings.add(new Row(finding, findings.size())));
            rows = Collections.unmodifiableList(findings);
            List<String> messages = new ArrayList<>();
            if (!outline.getMissingSection().getStatus().isExecuted()) {
                messages.add("Missing declaration detection disabled.");
            } else if (outline.getMissing().isEmpty()) {
                messages.add("No missing entity declarations.");
            }
            if (!outline.getMisplacedSection().getStatus().isExecuted()) {
                messages.add("Misplaced declaration detection disabled.");
            } else if (outline.getMisplaced().isEmpty()) {
                messages.add("No misplaced entity declarations.");
            }
            emptyMessage = String.join(" ", messages);
        }

        static ReportData of(DeclarationReportOutline outline) {
            return new ReportData(outline);
        }
    }

    static final class Row {
        final Object finding;
        final OWLEntity entity;
        final String issue;
        final String action;
        final Optional<OWLOntologyID> destination;
        final String destinationText;
        final String detail;
        final String selectionHeading;
        final String selectionInstruction;
        final Optional<String> selectionDestination;
        final Optional<String> selectionMethod;
        final boolean defaultDestination;
        final String entityIri;
        final String entityType;
        final int ordinal;
        private final boolean anonymous;
        private final String ontologyIri;
        private final String versionIri;

        private Row(MissingDeclarationFinding finding, int ordinal) {
            this(finding, finding.getEntity(), "Missing", "Add", finding.getPlacementOntology(), "",
                    finding.getPlacementMethod().map(MissingDeclarationFinding.PlacementMethod::getLabel), ordinal);
        }

        private Row(MisplacedDeclarationFinding finding, int ordinal) {
            this(finding, finding.getEntity(), "Misplaced", "Move", Optional.of(finding.getOwningOntology()),
                    " (based on: " + DeclarationReportOutline.shortRuleLabelOf(finding) + ")",
                    Optional.of(DeclarationReportOutline.shortRuleLabelOf(finding)), ordinal);
        }

        private Row(Object finding, OWLEntity entity, String issue, String action,
                    Optional<OWLOntologyID> destination, String ruleHint, Optional<String> method, int ordinal) {
            this.finding = finding;
            this.entity = entity;
            this.issue = issue;
            this.action = action;
            this.destination = destination;
            this.ordinal = ordinal;
            entityIri = entity.getIRI().toString();
            entityType = entity.getEntityType().getName();
            destinationText = destination.map(OntologyIdFormat::format).orElse("No unique suggested destination");
            detail = destination.isPresent()
                    ? "Suggested fix: " + action + " the declaration axiom to " + destinationText + ruleHint
                    : "Suggested fix: (No unique location found; choose one when resolving)";
            selectionHeading = issue + " " + entity.getEntityType().getPrintName().toLowerCase(Locale.ROOT)
                    + " declaration";
            selectionInstruction = finding instanceof MissingDeclarationFinding
                    ? "Add a declaration for " : "Move the declaration for ";
            selectionDestination = destination.map(Row::shortDestination);
            selectionMethod = destination.isPresent() ? method : Optional.empty();
            defaultDestination = finding instanceof MissingDeclarationFinding
                    && ((MissingDeclarationFinding) finding).getPlacementMethod()
                    .filter(value -> value == MissingDeclarationFinding.PlacementMethod.CURRENT_ONTOLOGY_DEFAULT)
                    .isPresent();
            anonymous = destination.map(OWLOntologyID::isAnonymous).orElse(false);
            ontologyIri = destination.map(id -> id.isAnonymous() ? id.toString()
                    : id.getOntologyIRI().get().toString()).orElse("");
            versionIri = destination.map(id -> id.getVersionIRI().isPresent()
                    ? id.getVersionIRI().get().toString() : "").orElse("");
        }

        private static String shortDestination(OWLOntologyID id) {
            if (id.getOntologyIRI().isPresent()) {
                String shortForm = id.getOntologyIRI().get().getShortForm();
                if (!shortForm.isEmpty()) {
                    return shortForm;
                }
            }
            return OntologyIdFormat.format(id);
        }
    }

    /** One primary header key, with ascending deterministic ties even for descending sorts. */
    static class Sorter extends TableRowSorter<DeclarationCheckTableModel> {

        Sorter(DeclarationCheckTableModel model) {
            super(model);
            // Sorting needs the whole cached key, while JTable/clipboard/accessibility consumers
            // should still see ordinary entity/string cell values from the presentation model.
            setModelWrapper(new ModelWrapper<DeclarationCheckTableModel, Integer>() {
                @Override
                public DeclarationCheckTableModel getModel() {
                    return model;
                }

                @Override
                public int getColumnCount() {
                    return model.getColumnCount();
                }

                @Override
                public int getRowCount() {
                    return model.getRowCount();
                }

                @Override
                public Object getValueAt(int row, int column) {
                    return model.row(row);
                }

                @Override
                public Integer getIdentifier(int row) {
                    return row;
                }
            });
            setMaxSortKeys(1);
            setSortable(CHECKED, false);
            setSortKeys(Collections.singletonList(new RowSorter.SortKey(ENTITY, SortOrder.ASCENDING)));
        }

        @Override
        protected boolean useToString(int column) {
            return false;
        }

        @Override
        public Comparator<Row> getComparator(int column) {
            boolean descending = !getSortKeys().isEmpty()
                    && getSortKeys().get(0).getSortOrder() == SortOrder.DESCENDING;
            int direction = descending ? -1 : 1;
            Comparator<Row> entityTies = Comparator.comparing((Row row) -> row.entityIri)
                    .thenComparing(row -> row.entityType).thenComparingInt(row -> row.ordinal);
            Comparator<Row> comparison;
            if (column == DESTINATION) {
                comparison = (a, b) -> compareDestinations(a, b, direction);
                comparison = comparison.thenComparing(row -> row.action).thenComparing(entityTies);
            } else if (column == ISSUE) {
                comparison = (a, b) -> direction * a.issue.compareTo(b.issue);
                comparison = comparison.thenComparing(entityTies);
            } else if (column == ACTION) {
                comparison = (a, b) -> direction * a.action.compareTo(b.action);
                comparison = comparison.thenComparing((a, b) -> compareDestinations(a, b, 1))
                        .thenComparing(entityTies);
            } else {
                comparison = (a, b) -> direction * a.entityIri.compareTo(b.entityIri);
                comparison = comparison.thenComparing(row -> row.entityType).thenComparingInt(row -> row.ordinal);
            }
            // DefaultRowSorter reverses the entire comparator for DESCENDING. Compensate so only
            // the primary key reverses, and absent suggestions remain last in either direction.
            return descending ? comparison.reversed() : comparison;
        }

        private static int compareDestinations(Row a, Row b, int direction) {
            if (!a.destination.isPresent() || !b.destination.isPresent()) {
                return a.destination.isPresent() ? -1 : b.destination.isPresent() ? 1 : 0;
            }
            int comparison = Boolean.compare(a.anonymous, b.anonymous);
            if (comparison == 0) {
                comparison = a.ontologyIri.compareTo(b.ontologyIri);
            }
            if (comparison == 0) {
                comparison = a.versionIri.compareTo(b.versionIri);
            }
            return direction * comparison;
        }
    }
}
