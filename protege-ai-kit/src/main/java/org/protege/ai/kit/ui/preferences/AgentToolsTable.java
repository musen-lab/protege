package org.protege.ai.kit.ui.preferences;

import org.protege.ai.core.AgentToolInputContractFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.ChangeEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.event.TableColumnModelListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/** Native table presentation and lazy, independently expanded tool parameter metadata. */
final class AgentToolsTable extends JTable {
    record ToolMetadata(String name, String description, Class<? extends Record> inputType) {}
    private record Parameter(String name, String description) {}
    private static final Logger logger = LoggerFactory.getLogger(AgentToolsTable.class);
    private final List<ToolRow> rows;
    private final List<SwingWorker<List<Parameter>, Void>> workers = new ArrayList<>();
    private final Supplier<AgentToolInputContractFactory> contracts;
    private final int minimumRowHeight;
    private boolean measuring;
    private boolean disposed;

    AgentToolsTable(List<ToolMetadata> tools, Supplier<AgentToolInputContractFactory> contracts) {
        this.contracts = contracts;
        rows = tools.stream().map(ToolRow::new).toList();
        setModel(new ToolsModel());
        // Same defaults and adjustments as the Installed plugins group's PluginInfoTable.
        minimumRowHeight = getRowHeight() + 10;
        setRowHeight(minimumRowHeight);
        getColumnModel().setColumnMargin(6);
        setGridColor(Color.LIGHT_GRAY);
        setShowHorizontalLines(true);
        setShowVerticalLines(false);
        setFillsViewportHeight(true);
        setPreferredScrollableViewportSize(new Dimension(650, 340));
        // Retain selection/lead indices for keyboard navigation, but never paint a row highlight.
        setSelectionBackground(getBackground());
        setSelectionForeground(getForeground());
        getTableHeader().setReorderingAllowed(false);
        getColumnModel().getColumn(0).setPreferredWidth(180);
        getColumnModel().getColumn(0).setMaxWidth(220);
        var disclosure = getColumnModel().getColumn(1);
        disclosure.setMinWidth(30);
        disclosure.setMaxWidth(30);
        disclosure.setCellRenderer(new DisclosureRenderer());
        disclosure.setCellEditor(new DisclosureEditor());
        getColumnModel().getColumn(2).setPreferredWidth(330);
        getColumnModel().getColumn(0).setCellRenderer(new NameRenderer());
        getColumnModel().getColumn(2).setCellRenderer((table, value, selected, focus, row, column) -> {
            var tool = rows.get(convertRowIndexToModel(row));
            tool.description.setFont(getFont());
            tool.details.setFont(getFont());
            tool.cell.setBackground(getBackground());
            tool.description.setForeground(getForeground());
            tool.details.setForeground(getForeground());
            return tool.cell;
        });
        getAccessibleContext().setAccessibleName("Installed tools");
        getAccessibleContext().setAccessibleDescription("Registered tool names and descriptions. Use the parameter disclosure cell or Space to expand the selected row.");
        bindDisclosure("SPACE", "toggleParameters", null);
        bindDisclosure("RIGHT", "showParameters", true);
        bindDisclosure("LEFT", "hideParameters", false);
        getColumnModel().addColumnModelListener(new TableColumnModelListener() {
            @Override public void columnMarginChanged(ChangeEvent event) { updateRowHeights(); }
            @Override public void columnAdded(TableColumnModelEvent event) {}
            @Override public void columnRemoved(TableColumnModelEvent event) {}
            @Override public void columnMoved(TableColumnModelEvent event) {}
            @Override public void columnSelectionChanged(ListSelectionEvent event) {}
        });
    }

    private void bindDisclosure(String key, String action, Boolean expanded) {
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key), action);
        getActionMap().put(action, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                int row = getSelectedRow();
                if (row < 0 || disposed) return;
                if (isEditing()) getCellEditor().cancelCellEditing();
                boolean value = expanded == null ? !rows.get(convertRowIndexToModel(row)).expanded : expanded;
                getModel().setValueAt(value, convertRowIndexToModel(row), 1);
            }
        });
    }

    @Override public String getToolTipText(MouseEvent event) {
        int row = rowAtPoint(event.getPoint());
        if (row >= 0 && columnAtPoint(event.getPoint()) == 1) {
            var tool = rows.get(convertRowIndexToModel(row));
            return (tool.expanded ? "Hide" : "Show") + " parameters for " + tool.metadata.name();
        }
        return null;
    }

    @Override public void doLayout() {
        super.doLayout();
        updateRowHeights();
    }

    private void updateRowHeights() {
        if (rows == null || measuring || getColumnCount() != 3) return;
        measuring = true;
        try {
            for (int row = 0; row < getRowCount(); row++) {
                int height = minimumRowHeight;
                for (int column : new int[]{0, 2}) {
                    var component = prepareRenderer(getCellRenderer(row, column), row, column);
                    int width = Math.max(1, getColumnModel().getColumn(column).getWidth() - getColumnModel().getColumnMargin());
                    component.setSize(width, Short.MAX_VALUE);
                    // The first pass gives wrapping text its width; the next uses its resulting height.
                    for (int pass = 0; pass < 3; pass++) layoutRenderer(component);
                    height = Math.max(height, component.getPreferredSize().height + getRowMargin());
                }
                if (getRowHeight(row) != height) setRowHeight(row, height);
            }
        } finally { measuring = false; }
    }

    private static void layoutRenderer(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents()) layoutRenderer(child);
        }
    }

    void dispose() {
        disposed = true;
        if (isEditing()) getCellEditor().cancelCellEditing();
        List.copyOf(workers).forEach(worker -> worker.cancel(true));
        workers.clear();
    }

    private final class ToolsModel extends AbstractTableModel {
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public String getColumnName(int column) {
            return switch (column) { case 0 -> "Name"; case 2 -> "Description"; default -> ""; };
        }
        @Override public Class<?> getColumnClass(int column) { return column == 1 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int row, int column) { return column == 1; }
        @Override public Object getValueAt(int row, int column) {
            var tool = rows.get(row);
            return switch (column) {
                case 0 -> tool.metadata.name();
                case 1 -> tool.expanded;
                default -> tool.metadata.description();
            };
        }
        @Override public void setValueAt(Object value, int row, int column) {
            if (disposed || column != 1 || !(value instanceof Boolean expanded)) return;
            var tool = rows.get(row);
            tool.expanded = expanded;
            tool.details.setVisible(expanded);
            if (expanded && !tool.requested) {
                tool.requested = true;
                loadParameters(tool);
            }
            tool.updateAccessibleDescription();
            fireTableRowsUpdated(row, row);
            updateRowHeights();
            revalidate();
            repaint();
        }
    }

    private final class ToolRow {
        private final ToolMetadata metadata;
        private final JPanel cell = new JPanel(new BorderLayout());
        private final JTextArea description;
        private final ParameterDetails details = new ParameterDetails();
        private boolean expanded;
        private boolean requested;

        ToolRow(ToolMetadata metadata) {
            this.metadata = metadata;
            description = wrappingText(metadata.description());
            cell.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 0));
            cell.add(description, BorderLayout.NORTH);
            cell.add(details, BorderLayout.CENTER);
            details.getAccessibleContext().setAccessibleName("Parameters for " + metadata.name());
            details.setMessage("Loading parameters…");
            details.setVisible(false);
            updateAccessibleDescription();
        }

        void updateAccessibleDescription() {
            cell.getAccessibleContext().setAccessibleName(metadata.description()
                    + (expanded ? "\n" + details.getAccessibleContext().getAccessibleDescription() : ""));
        }
    }

    private void loadParameters(ToolRow tool) {
        var worker = new SwingWorker<List<Parameter>, Void>() {
            @Override protected List<Parameter> doInBackground() {
                // Read the same contract as tool adapters, without constructing or executing any tool.
                var schema = contracts.get().forType(tool.metadata.inputType()).getInputSchema();
                var parameters = new ArrayList<Parameter>();
                schema.path("properties").fields().forEachRemaining(property -> {
                    String description = property.getValue().path("description").asText("");
                    parameters.add(new Parameter(property.getKey(), description.isBlank() ? "No description provided." : description));
                });
                return List.copyOf(parameters);
            }
            @Override protected void done() {
                workers.remove(this);
                if (disposed || isCancelled()) return;
                try {
                    tool.details.showParameters(get());
                } catch (CancellationException e) {
                    return;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException e) {
                    logger.warn("Cannot describe agent tool parameters", e.getCause());
                    tool.details.setMessage("Parameter details are not available for this tool.");
                }
                tool.updateAccessibleDescription();
                updateRowHeights();
                revalidate();
                repaint();
            }
        };
        workers.add(worker);
        worker.execute();
    }

    private static JTextArea wrappingText(String value) { return new WrappingText(value); }

    private static final class WrappingText extends JTextArea {
        private int preferredWidth = 1;
        WrappingText(String value) {
            super(value);
            setEditable(false);
            setLineWrap(true);
            setWrapStyleWord(true);
            setOpaque(false);
            setBorder(null);
        }
        @Override public Dimension getPreferredSize() { return new Dimension(preferredWidth, super.getPreferredSize().height); }
    }

    private static final class NameRenderer implements TableCellRenderer {
        private final JTextArea text = wrappingText("");
        NameRenderer() { text.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 0)); }
        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            text.setText(value.toString());
            text.setFont(table.getFont());
            text.setForeground(table.getForeground());
            text.setBackground(table.getBackground());
            text.setOpaque(true);
            return text;
        }
    }

    private static JToggleButton disclosureButton() {
        var button = new JToggleButton(new DisclosureIcon(false)) {
            @Override protected void paintComponent(Graphics graphics) {
                // Native toggle UIs may fill selected/edited cells even with contentAreaFilled=false.
                // Paint only the chevron and a small unfilled keyboard-focus outline, never row chrome.
                Icon icon = isSelected() ? getSelectedIcon() : getIcon();
                int x = (getWidth() - icon.getIconWidth()) / 2;
                icon.paintIcon(this, graphics, x, 5);
                if (hasFocus() || Boolean.TRUE.equals(getClientProperty("disclosureFocus"))) {
                    graphics.setColor(getForeground());
                    graphics.drawRoundRect(x - 3, 2, icon.getIconWidth() + 5, icon.getIconHeight() + 5, 4, 4);
                }
            }
        };
        button.setSelectedIcon(new DisclosureIcon(true));
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setBorder(BorderFactory.createEmptyBorder());
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setVerticalAlignment(SwingConstants.TOP);
        button.setMargin(new Insets(5, 0, 0, 0));
        return button;
    }

    private static void configureDisclosure(JToggleButton button, JTable table, boolean expanded, boolean focus, int row) {
        button.setSelected(expanded);
        button.putClientProperty("disclosureFocus", focus);
        button.setBackground(table.getBackground());
        button.setForeground(table.getForeground());
        button.setFont(table.getFont());
        String name = table.getValueAt(row, 0).toString();
        button.getAccessibleContext().setAccessibleName((expanded ? "Hide" : "Show") + " parameters for " + name);
        button.getAccessibleContext().setAccessibleDescription("Expand or collapse parameter details for " + name);
    }

    private static final class DisclosureRenderer implements TableCellRenderer {
        private final JToggleButton button = disclosureButton();
        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            configureDisclosure(button, table, Boolean.TRUE.equals(value), focus, row);
            return button;
        }
    }

    private static final class DisclosureEditor extends AbstractCellEditor implements TableCellEditor {
        private final JToggleButton button = disclosureButton();
        DisclosureEditor() { button.addActionListener(event -> stopCellEditing()); }
        @Override public Object getCellEditorValue() { return button.isSelected(); }
        @Override public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
            configureDisclosure(button, table, Boolean.TRUE.equals(value), true, row);
            return button;
        }
    }

    /** Shared measured columns create hanging descriptions without interpreting metadata as markup. */
    private static final class ParameterDetails extends JPanel {
        private record Line(JLabel bullet, WrappingText name, JLabel colon, JTextArea description) {}
        private final List<Line> lines = new ArrayList<>();
        private JTextArea message;

        ParameterDetails() {
            super(new GridBagLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        }

        void setMessage(String value) {
            removeAll();
            lines.clear();
            message = wrappingText(value);
            message.setFont(getFont());
            message.setForeground(getForeground());
            add(message, cell(0, 0, 1, new Insets(0, 0, 0, 0)));
            addFiller(1);
            getAccessibleContext().setAccessibleDescription(value);
        }

        void showParameters(List<Parameter> parameters) {
            if (parameters.isEmpty()) { setMessage("This tool has no parameters."); return; }
            removeAll();
            lines.clear();
            message = null;
            var summary = new StringBuilder();
            for (var parameter : parameters) {
                int row = lines.size();
                var name = new WrappingText(parameter.name());
                name.getAccessibleContext().setAccessibleName("Parameter name: " + parameter.name());
                var description = wrappingText(parameter.description());
                description.getAccessibleContext().setAccessibleName("Parameter description: " + parameter.name());
                var line = new Line(new JLabel("•"), name, new JLabel(":"), description);
                lines.add(line);
                add(line.bullet(), cell(0, row, 0, new Insets(0, 0, 6, 5)));
                add(name, cell(1, row, 0, new Insets(0, 0, 6, 4)));
                add(line.colon(), cell(2, row, 0, new Insets(0, 0, 6, 8)));
                add(description, cell(3, row, 1, new Insets(0, 0, 6, 0)));
                if (!summary.isEmpty()) summary.append('\n');
                summary.append("• ").append(parameter.name()).append(": ").append(parameter.description());
            }
            addFiller(lines.size());
            setFont(getFont());
            setForeground(getForeground());
            getAccessibleContext().setAccessibleDescription(summary.toString());
        }

        private static GridBagConstraints cell(int column, int row, double weight, Insets insets) {
            return new GridBagConstraints(column, row, 1, 1, weight, 0,
                    GridBagConstraints.NORTHWEST, GridBagConstraints.HORIZONTAL, insets, 0, 0);
        }

        private void addFiller(int row) {
            var filler = cell(0, row, 1, new Insets(0, 0, 0, 0));
            filler.gridwidth = 4;
            filler.weighty = 1;
            add(Box.createVerticalGlue(), filler);
        }

        @Override public void setFont(Font font) {
            super.setFont(font);
            if (font == null) return;
            if (message != null) message.setFont(font);
            if (lines != null) for (var line : lines) {
                line.bullet().setFont(font);
                line.name().setFont(font.deriveFont(Font.ITALIC));
                line.colon().setFont(font);
                line.description().setFont(font);
            }
        }

        @Override public void setForeground(Color color) {
            super.setForeground(color);
            if (message != null) message.setForeground(color);
            if (lines != null) for (var line : lines) {
                line.bullet().setForeground(color);
                line.name().setForeground(color);
                line.colon().setForeground(color);
                line.description().setForeground(color);
            }
        }

        @Override public void doLayout() {
            if (!lines.isEmpty()) {
                var metrics = getFontMetrics(getFont().deriveFont(Font.ITALIC));
                int longest = lines.stream().mapToInt(line -> metrics.stringWidth(line.name().getText()) + 2).max().orElse(1);
                int fixed = lines.getFirst().bullet().getPreferredSize().width + lines.getFirst().colon().getPreferredSize().width + 17;
                int available = Math.max(1, getWidth() - getInsets().left - getInsets().right - fixed);
                // Reserve room for descriptions even when a parameter name is unusually long.
                int nameWidth = Math.min(longest, Math.max(1, (int) (available * .4)));
                lines.forEach(line -> line.name().preferredWidth = nameWidth);
            }
            super.doLayout();
        }

        @Override public Dimension getPreferredSize() { return new Dimension(1, super.getPreferredSize().height); }
        @Override public Dimension getMinimumSize() { return new Dimension(1, getFontMetrics(getFont()).getHeight()); }
    }

    private record DisclosureIcon(boolean expanded) implements Icon {
        @Override public int getIconWidth() { return 14; }
        @Override public int getIconHeight() { return 14; }
        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var g = (Graphics2D) graphics.create();
            try {
                g.translate(x, y);
                g.setColor(component.getForeground());
                g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                var path = new Path2D.Float();
                if (expanded) { path.moveTo(3, 5); path.lineTo(7, 9); path.lineTo(11, 5); }
                else { path.moveTo(5, 3); path.lineTo(9, 7); path.lineTo(5, 11); }
                g.draw(path);
            } finally { g.dispose(); }
        }
    }
}
