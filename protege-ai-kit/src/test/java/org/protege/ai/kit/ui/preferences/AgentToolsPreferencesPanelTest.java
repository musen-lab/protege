package org.protege.ai.kit.ui.preferences;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.protege.ai.kit.tools.FindEntitiesTool;
import org.protege.editor.core.ui.preferences.PreferencesLayoutPanel;
import org.protege.editor.owl.OWLEditorKit;

import javax.accessibility.AccessibleState;
import javax.swing.*;
import java.beans.PropertyChangeListener;
import java.awt.image.BufferedImage;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class AgentToolsPreferencesPanelTest {
    public record Arguments(@JsonProperty("search_text") @JsonPropertyDescription("Text <literal> & case-sensitive") String query,
                            String undocumented) {}
    private static final String HANGING_DESCRIPTION = "Lorem ipsum readable parameter description with literal <values> & details. "
            + "Lorem ipsum readable parameter description with literal <values> & details. "
            + "Lorem ipsum readable parameter description with literal <values> & details. "
            + "Lorem ipsum readable parameter description with literal <values> & details.";
    public record HangingArguments(@JsonPropertyDescription(HANGING_DESCRIPTION) String wideParameterName,
                                   @JsonPropertyDescription(HANGING_DESCRIPTION) String prmNm) {}
    public record Empty() {}
    public record Unsupported(Object value) {}
    private static final String LONG_NAME = "parameter_abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyz";
    public record LongArguments(@JsonProperty(LONG_NAME)
            @JsonPropertyDescription("Long input explanation with literal <values> & readable wrapping. "
                    + "This description must remain readable below the tool description when the table narrows. "
                    + "This description must remain readable below the tool description when the table narrows. "
                    + "This description must remain readable below the tool description when the table narrows. "
                    + "This description must remain readable below the tool description when the table narrows.") String value) {}

    private static final class TestTool<I extends Record> implements AgentTool<I> {
        private final String name;
        private final String description;
        private final Class<I> input;
        private int disposals;
        TestTool(String name, String description, Class<I> input) { this.name = name; this.description = description; this.input = input; }
        @Override public String getName() { return name; }
        @Override public String getDescription() { return description; }
        @Override public Class<I> getInputType() { return input; }
        @Override public String execute(I arguments) { throw new AssertionError("Preferences must not execute tools"); }
        @Override public void dispose() { disposals++; }
    }

    private static <I extends Record> AgentToolPlugin<I> source(AgentTool<I> tool) throws Exception {
        @SuppressWarnings("unchecked") var plugin = (AgentToolPlugin<I>) mock(AgentToolPlugin.class);
        when(plugin.getId()).thenReturn(tool.getName());
        when(plugin.newInstance()).thenReturn(tool);
        return plugin;
    }
    static OWLEditorKit editor(AgentToolRegistry registry) {
        var editor = mock(OWLEditorKit.class);
        when(editor.get(AgentToolRegistry.ID)).thenReturn(registry);
        return editor;
    }
    private static AgentToolsPreferencesPanel panel(AgentToolRegistry registry) {
        var panel = new AgentToolsPreferencesPanel();
        panel.setup(AgentToolsPreferencesPanel.LABEL, editor(registry));
        panel.initialise();
        panel.setSize(1000, 420);
        for (int i = 0; i < 8; i++) layout(panel);
        return panel;
    }
    static <T> List<T> components(Container root, Class<T> type) {
        var result = new ArrayList<T>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) result.add(type.cast(child));
            if (child instanceof Container container) result.addAll(components(container, type));
        }
        return result;
    }
    private static JTable table(AgentToolsPreferencesPanel panel) { return components(panel, JTable.class).getFirst(); }
    private static int row(JTable table, String name) {
        for (int i = 0; i < table.getRowCount(); i++) if (table.getValueAt(i, 0).equals(name)) return i;
        throw new AssertionError("Missing tool " + name);
    }
    private static JToggleButton disclosure(JTable table, int row) {
        return (JToggleButton) table.prepareRenderer(table.getCellRenderer(row, 1), row, 1);
    }
    private static void click(JTable table, int row) {
        assertTrue(table.editCellAt(row, 1));
        ((JToggleButton) table.getEditorComponent()).doClick(0);
        assertFalse(table.isEditing());
    }
    private static Container descriptionCell(JTable table, int row) {
        var cell = (Container) table.prepareRenderer(table.getCellRenderer(row, 2), row, 2);
        var bounds = table.getCellRect(row, 2, false);
        cell.setSize(bounds.width, bounds.height);
        for (int i = 0; i < 3; i++) layout(cell);
        return cell;
    }
    private static JComponent details(JTable table, int row) {
        return components(descriptionCell(table, row), JPanel.class).stream()
                .filter(value -> ("Parameters for " + table.getValueAt(row, 0)).equals(value.getAccessibleContext().getAccessibleName()))
                .findFirst().orElseThrow();
    }
    private static String detailText(JComponent details) { return details.getAccessibleContext().getAccessibleDescription(); }
    private static boolean hasMessage(AgentToolsPreferencesPanel panel, String message) {
        return components(panel, JLabel.class).stream().anyMatch(label -> message.equals(label.getText()));
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    private static void awaitText(JComponent area, Predicate<String> expected) throws Exception {
        var ready = new CountDownLatch(1);
        PropertyChangeListener listener = event -> { if (expected.test(detailText(area))) ready.countDown(); };
        SwingUtilities.invokeAndWait(() -> {
            area.getAccessibleContext().addPropertyChangeListener(listener);
            if (expected.test(detailText(area))) ready.countDown();
        });
        try { assertTrue("Parameter metadata did not finish loading", ready.await(10, TimeUnit.SECONDS)); }
        finally { SwingUtilities.invokeAndWait(() -> area.getAccessibleContext().removePropertyChangeListener(listener)); }
    }

    @Test public void realTableMatchesInstalledPluginsFontGridAndGroupStyles() throws Exception {
        var registry = new AgentToolRegistry(List.of(source(new TestTool<>("short", "Short description", Empty.class))));
        try {
            SwingUtilities.invokeAndWait(() -> {
                var panel = panel(registry);
                var table = table(panel);
                var nativeDefaults = new JTable();
                assertEquals(nativeDefaults.getFont(), table.getFont());
                assertEquals(nativeDefaults.getTableHeader().getFont(), table.getTableHeader().getFont());
                assertEquals(nativeDefaults.getRowHeight() + 10, table.getRowHeight(0));
                assertEquals(6, table.getColumnModel().getColumnMargin());
                assertEquals(Color.LIGHT_GRAY, table.getGridColor());
                assertTrue(table.getShowHorizontalLines());
                assertFalse(table.getShowVerticalLines());
                assertEquals("Name", table.getColumnName(0));
                assertEquals("Description", table.getColumnName(2));
                assertFalse(table.isCellEditable(0, 0));
                assertFalse(table.isCellEditable(0, 2));
                var nativeGroup = new PreferencesLayoutPanel();
                nativeGroup.addGroup("Installed plugins");
                var label = components(panel, JLabel.class).stream().filter(value -> "Installed tools".equals(value.getText())).findFirst().orElseThrow();
                assertEquals(components(nativeGroup, JLabel.class).getFirst().getFont(), label.getFont());
                assertFalse(hasMessage(panel, "Available tools"));
                var scroll = components(panel, JScrollPane.class).getFirst();
                var labelPoint = SwingUtilities.convertPoint(label.getParent(), label.getLocation(), panel);
                var tablePoint = SwingUtilities.convertPoint(scroll.getParent(), scroll.getLocation(), panel);
                assertTrue("Native group label aligns with table header, not the middle of its viewport",
                        labelPoint.y < tablePoint.y + table.getTableHeader().getPreferredSize().height);
                var name = table.prepareRenderer(table.getCellRenderer(0, 0), 0, 0);
                var description = components(descriptionCell(table, 0), JTextArea.class).getFirst();
                assertEquals(table.getFont(), name.getFont());
                assertEquals(table.getFont(), description.getFont());
                panel.dispose();
            });
        } finally { registry.dispose(); }
    }

    @Test public void populatesRealRegistryMetadataAndExpandsIndependentNativeTableRows() throws Exception {
        var mapper = ToolJsonConfiguration.createJsonMapper();
        var builtin = new FindEntitiesTool(() -> { throw new AssertionError("Must not access ontology"); }, new ToolJsonCodec(mapper.reader(), mapper.writer()));
        var renamed = new TestTool<>("renamed", "Description <not HTML> & plain text", Arguments.class);
        var registry = new AgentToolRegistry(List.of(source(builtin), source(renamed)));
        var panel = new AtomicReference<AgentToolsPreferencesPanel>();
        var builtinDetails = new AtomicReference<JComponent>();
        var renamedDetails = new AtomicReference<JComponent>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.set(panel(registry));
                var table = table(panel.get());
                assertEquals(2, table.getRowCount());
                assertEquals(builtin.getDescription(), table.getValueAt(0, 2));
                assertEquals(renamed.getDescription(), table.getValueAt(1, 2));
                click(table, 0); click(table, 1);
                builtinDetails.set(details(table, 0)); renamedDetails.set(details(table, 1));
            });
            awaitText(builtinDetails.get(), value -> value.contains("• query: Nonblank case-insensitive"));
            awaitText(renamedDetails.get(), value -> value.contains("• search_text: Text <literal> & case-sensitive") && value.contains("• undocumented: No description provided."));
            SwingUtilities.invokeAndWait(() -> {
                var table = table(panel.get());
                int expandedHeight = table.getRowHeight(1);
                click(table, 1);
                assertFalse(renamedDetails.get().isVisible());
                assertTrue(builtinDetails.get().isVisible());
                assertEquals(false, table.getValueAt(1, 1));
                assertEquals(true, table.getValueAt(0, 1));
                assertTrue(table.getRowHeight(1) < expandedHeight);
                assertEquals("Show parameters for renamed", disclosure(table, 1).getAccessibleContext().getAccessibleName());
                assertEquals("Hide parameters for findEntities", disclosure(table, 0).getAccessibleContext().getAccessibleName());
                assertTrue(disclosure(table, 0).getAccessibleContext().getAccessibleStateSet().contains(AccessibleState.CHECKED));
                assertItalicNamesOnly(renamedDetails.get(), "search_text", "undocumented");
                click(table, 1);
                assertTrue(renamedDetails.get().isVisible());
                assertTrue(descriptionCell(table, 1).getAccessibleContext().getAccessibleName().contains("search_text"));
                panel.get().applyChanges(); panel.get().dispose();
                assertEquals(List.of("findEntities", "renamed"), registry.listTools());
            });
            assertEquals(0, renamed.disposals);
        } finally { registry.dispose(); }
    }

    @Test public void emptyAndUnavailableWindowsKeepAnEmptyNativeTableAndExplanatoryMessage() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var empty = new AgentToolRegistry(List.of());
            var panel = panel(empty);
            assertTrue(hasMessage(panel, "No tools are registered for this window."));
            assertEquals(0, table(panel).getRowCount());
            panel.dispose();
            var noWindow = new AgentToolsPreferencesPanel();
            noWindow.setup(AgentToolsPreferencesPanel.LABEL, null); noWindow.initialise();
            assertTrue(hasMessage(noWindow, "Agent tools are available in an ontology window."));
            assertEquals(0, table(noWindow).getRowCount()); noWindow.dispose();
            var unavailable = new AgentToolsPreferencesPanel();
            unavailable.setup(AgentToolsPreferencesPanel.LABEL, mock(OWLEditorKit.class)); unavailable.initialise();
            assertTrue(hasMessage(unavailable, "The agent tool registry is not available for this window."));
            unavailable.dispose(); empty.dispose();
        });
    }

    @Test public void handlesParameterlessAndUnsupportedContractsGracefully() throws Exception {
        var registry = new AgentToolRegistry(List.of(source(new TestTool<>("noArgs", "No arguments", Empty.class)), source(new TestTool<>("unsupported", "Not adaptable", Unsupported.class))));
        var panel = new AtomicReference<AgentToolsPreferencesPanel>();
        var emptyDetails = new AtomicReference<JComponent>(); var failedDetails = new AtomicReference<JComponent>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.set(panel(registry)); var table = table(panel.get());
                click(table, 0); click(table, 1);
                emptyDetails.set(details(table, 0)); failedDetails.set(details(table, 1));
            });
            awaitText(emptyDetails.get(), "This tool has no parameters."::equals);
            awaitText(failedDetails.get(), "Parameter details are not available for this tool."::equals);
        } finally { SwingUtilities.invokeAndWait(() -> panel.get().dispose()); registry.dispose(); }
    }

    @Test public void pendingDetailsAreOffEdtCanCollapseAndAreCancelledOnDispose() throws Exception {
        var started = new CountDownLatch(1); var interrupted = new CountDownLatch(1); var release = new CountDownLatch(1);
        var panel = new AtomicReference<AgentToolsPreferencesPanel>();
        var registry = new AgentToolRegistry(List.of(source(new TestTool<>("slow", "Slow metadata", Empty.class))));
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.set(new AgentToolsPreferencesPanel(() -> {
                    assertFalse(SwingUtilities.isEventDispatchThread()); started.countDown();
                    try { release.await(); } catch (InterruptedException e) { interrupted.countDown(); Thread.currentThread().interrupt(); }
                    return new AgentToolInputContractFactory(ToolJsonConfiguration.createJsonMapper());
                }));
                panel.get().setup(AgentToolsPreferencesPanel.LABEL, editor(registry)); panel.get().initialise();
                click(table(panel.get()), 0);
                assertEquals("Loading parameters…", detailText(details(table(panel.get()), 0)));
            });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                click(table(panel.get()), 0); assertFalse(details(table(panel.get()), 0).isVisible());
                panel.get().dispose(); assertEquals(0, panel.get().getComponentCount());
                assertEquals(List.of("slow"), registry.listTools());
            });
            assertTrue(interrupted.await(10, TimeUnit.SECONDS));
        } finally { release.countDown(); registry.dispose(); }
    }

    @Test public void completedMetadataStaysCollapsedAndIsCachedForReexpansion() throws Exception {
        var started = new CountDownLatch(1); var release = new CountDownLatch(1); var loads = new AtomicInteger();
        var panel = new AtomicReference<AgentToolsPreferencesPanel>(); var area = new AtomicReference<JComponent>();
        var registry = new AgentToolRegistry(List.of(source(new TestTool<>("cached", "Cached metadata", Empty.class))));
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.set(new AgentToolsPreferencesPanel(() -> {
                    loads.incrementAndGet(); started.countDown();
                    try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
                    return new AgentToolInputContractFactory(ToolJsonConfiguration.createJsonMapper());
                }));
                panel.get().setup(AgentToolsPreferencesPanel.LABEL, editor(registry)); panel.get().initialise();
                click(table(panel.get()), 0); area.set(details(table(panel.get()), 0));
            });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> click(table(panel.get()), 0)); release.countDown();
            awaitText(area.get(), "This tool has no parameters."::equals);
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(area.get().isVisible()); assertEquals(false, table(panel.get()).getValueAt(0, 1));
                click(table(panel.get()), 0); assertTrue(area.get().isVisible());
                assertEquals("This tool has no parameters.", detailText(area.get())); assertEquals(1, loads.get());
            });
        } finally { release.countDown(); SwingUtilities.invokeAndWait(() -> panel.get().dispose()); registry.dispose(); }
    }

    @Test public void longDescriptionsResizeNativeRowsAndScrollWithoutClipping() throws Exception {
        String description = "Long <plain> tool description & details with wrapping. ".repeat(80);
        var registry = new AgentToolRegistry(List.of(source(new TestTool<>("longToolName".repeat(8), description, Arguments.class)), source(new TestTool<>("next", "Next row", Empty.class))));
        try {
            SwingUtilities.invokeAndWait(() -> {
                var panel = panel(registry); var table = table(panel);
                table.setSize(950, 300); for (int i = 0; i < 8; i++) table.doLayout();
                int wideHeight = table.getRowHeight(0);
                table.setSize(480, 300); for (int i = 0; i < 8; i++) table.doLayout();
                assertTrue(table.getRowHeight(0) > wideHeight);
                var cell = descriptionCell(table, 0); var area = components(cell, JTextArea.class).getFirst();
                assertEquals(description, area.getText()); assertTrue(area.getLineWrap());
                assertEquals(table.getFont(), area.getFont());
                assertTrue(area.getHeight() >= area.getPreferredSize().height);
                assertEquals(table.getCellRect(0, 2, false).x, table.getCellRect(1, 2, false).x);
                for (int i = 0; i < 8; i++) layout(panel);
                var scroll = components(panel, JScrollPane.class).getFirst();
                assertTrue(scroll.getVerticalScrollBar().isVisible());
                assertFalse(scroll.getHorizontalScrollBar().isVisible());
                panel.dispose();
            });
        } finally { registry.dispose(); }
    }

    @Test public void accessibleDisclosureAndKeyboardExpansionKeepItalicDetailsInDescriptionCell() throws Exception {
        var registry = new AgentToolRegistry(List.of(source(new TestTool<>("longParameterTool", "Description for long parameters", LongArguments.class)), source(new TestTool<>("short", "Another description", Empty.class))));
        var panel = new AtomicReference<AgentToolsPreferencesPanel>(); var area = new AtomicReference<JComponent>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.set(panel(registry)); var table = table(panel.get()); var button = disclosure(table, 0);
                assertTrue(button.isFocusable());
                assertFalse("Native filled focus chrome is replaced by a small unfilled outline", button.isFocusPainted());
                assertEquals(SwingConstants.TOP, button.getVerticalAlignment());
                assertNotNull(button.getIcon()); assertNotSame(button.getIcon(), button.getSelectedIcon());
                assertTrue(button.getText() == null || button.getText().isEmpty());
                table.setRowSelectionInterval(0, 0);
                assertEquals("toggleParameters", table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(KeyStroke.getKeyStroke("SPACE")));
                table.getActionMap().get("toggleParameters").actionPerformed(new ActionEvent(table, 0, ""));
                area.set(details(table, 0)); assertEquals(true, table.getValueAt(0, 1)); assertEquals(false, table.getValueAt(1, 1));
            });
            awaitText(area.get(), value -> value.contains(": Long input explanation"));
            SwingUtilities.invokeAndWait(() -> {
                var table = table(panel.get()); table.setSize(900, 300); for (int i = 0; i < 8; i++) table.doLayout();
                int wideHeight = table.getRowHeight(0); table.setSize(420, 300); for (int i = 0; i < 8; i++) table.doLayout();
                assertTrue(table.getRowHeight(0) > wideHeight);
                var cell = descriptionCell(table, 0); var description = components(cell, JTextArea.class).getFirst();
                assertEquals(table.getFont(), area.get().getFont());
                assertEquals(description.getX(), area.get().getX());
                assertTrue(area.get().getY() >= description.getY() + description.getHeight());
                assertItalicNamesOnly(area.get(), LONG_NAME);
                for (var text : components((Container) area.get(), JTextArea.class)) assertTextFits(text);
                table.getActionMap().get("hideParameters").actionPerformed(new ActionEvent(table, 0, ""));
                assertEquals(false, table.getValueAt(0, 1)); assertFalse(area.get().isVisible());
                table.getActionMap().get("showParameters").actionPerformed(new ActionEvent(table, 0, ""));
                assertEquals(true, table.getValueAt(0, 1)); assertTrue(area.get().isVisible());
            });
        } finally { SwingUtilities.invokeAndWait(() -> panel.get().dispose()); registry.dispose(); }
    }

    @Test public void selectedRowsAndDisclosureEditorsNeverPaintHighlightOrFilledChrome() throws Exception {
        var registry = new AgentToolRegistry(List.of(source(new TestTool<>("focus", "Description", Empty.class))));
        try {
            SwingUtilities.invokeAndWait(() -> {
                var panel = panel(registry); var table = table(panel);
                assertEquals(table.getBackground(), table.getSelectionBackground());
                assertEquals(table.getForeground(), table.getSelectionForeground());
                table.changeSelection(0, 1, false, false);
                assertEquals(0, table.getSelectedRow());
                for (int column : new int[]{0, 2}) {
                    var renderer = table.getCellRenderer(0, column).getTableCellRendererComponent(table,
                            table.getValueAt(0, column), true, true, 0, column);
                    assertEquals(table.getBackground(), renderer.getBackground());
                    if (renderer instanceof JTextArea text) assertEquals(table.getForeground(), text.getForeground());
                    if (renderer instanceof Container container) {
                        for (var text : components(container, JTextArea.class)) assertEquals(table.getForeground(), text.getForeground());
                    }
                }
                var renderer = (JToggleButton) table.getCellRenderer(0, 1).getTableCellRendererComponent(table, false, true, true, 0, 1);
                assertEquals(table.getBackground(), renderer.getBackground());
                assertFalse(renderer.isOpaque()); assertFalse(renderer.isContentAreaFilled()); assertFalse(renderer.isBorderPainted());
                table.setRowHeight(0, 100);
                assertTrue(table.editCellAt(0, 1));
                var editor = (JToggleButton) table.getEditorComponent();
                assertTrue(editor.isFocusable()); assertEquals(Boolean.TRUE, editor.getClientProperty("disclosureFocus"));
                assertFalse(editor.isOpaque()); assertFalse(editor.isContentAreaFilled()); assertFalse(editor.isBorderPainted());
                assertEquals(table.getBackground(), editor.getBackground());
                editor.setSize(30, 100);
                var image = new BufferedImage(30, 100, BufferedImage.TYPE_INT_ARGB);
                var graphics = image.createGraphics(); editor.paint(graphics); graphics.dispose();
                for (int y = 30; y < 100; y++) for (int x = 0; x < 30; x++) {
                    assertEquals("No filled editor background below the chevron/focus outline", 0, image.getRGB(x, y) >>> 24);
                }
                boolean focusPainted = false;
                for (int y = 0; y < 25; y++) for (int x = 0; x < 30; x++) focusPainted |= image.getRGB(x, y) >>> 24 != 0;
                assertTrue("Chevron/focus outline remains visible", focusPainted);
                table.getCellEditor().cancelCellEditing(); panel.dispose();
            });
        } finally { registry.dispose(); }
    }

    @Test public void moderatePreferredViewportUsesAvailablePanelSpaceWhenResized() throws Exception {
        var registry = new AgentToolRegistry(List.of());
        SwingUtilities.invokeAndWait(() -> {
            var panel = panel(registry); var scroll = components(panel, JScrollPane.class).getFirst();
            assertTrue(scroll.getPreferredSize().width >= 600 && scroll.getPreferredSize().width <= 700);
            assertEquals(650, table(panel).getPreferredScrollableViewportSize().width);
            int initial = scroll.getViewport().getExtentSize().width;
            panel.setSize(1400, 500); for (int i = 0; i < 8; i++) layout(panel);
            assertTrue("Table grows with available width", scroll.getViewport().getExtentSize().width >= initial + 350);
            assertTrue("Extra width is reserved for descriptions, not an oversized name column", table(panel).getColumnModel().getColumn(0).getWidth() <= 220);
            assertTrue(table(panel).getColumnModel().getColumn(2).getWidth() > table(panel).getColumnModel().getColumn(0).getWidth() * 2);
            var right = SwingUtilities.convertPoint(scroll.getParent(), scroll.getX() + scroll.getWidth(), scroll.getY(), panel);
            assertTrue("No unused wide area at the right", panel.getWidth() - right.x < 50);
            panel.setSize(720, 420); for (int i = 0; i < 8; i++) layout(panel);
            assertTrue(scroll.getViewport().getExtentSize().width < initial);
            assertTrue(scroll.getWidth() > 0); panel.dispose(); registry.dispose();
        });
    }

    @Test public void parameterColumnsUseItalicFontMetricsAndDescriptionsHangBelowTheirStart() throws Exception {
        var registry = new AgentToolRegistry(List.of(source(new TestTool<>("parameters", "Two parameter descriptions", HangingArguments.class))));
        var panel = new AtomicReference<AgentToolsPreferencesPanel>(); var parameters = new AtomicReference<JComponent>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.set(panel(registry)); panel.get().setSize(1200, 500); for (int i = 0; i < 8; i++) layout(panel.get());
                click(table(panel.get()), 0); parameters.set(details(table(panel.get()), 0));
            });
            awaitText(parameters.get(), text -> text.contains("prmNm: ") && text.contains("wideParameterName: "));
            SwingUtilities.invokeAndWait(() -> {
                var table = table(panel.get()); descriptionCell(table, 0);
                var texts = components((Container) parameters.get(), JTextArea.class);
                var names = texts.stream().filter(text -> text.getAccessibleContext().getAccessibleName().startsWith("Parameter name: ")).toList();
                var descriptions = texts.stream().filter(text -> text.getAccessibleContext().getAccessibleName().startsWith("Parameter description: ")).toList();
                var colons = components((Container) parameters.get(), JLabel.class).stream().filter(label -> label.getText().equals(":")).toList();
                assertEquals(2, names.size()); assertEquals(2, descriptions.size()); assertEquals(2, colons.size());
                assertEquals(names.get(0).getX(), names.get(1).getX());
                assertEquals(colons.get(0).getX(), colons.get(1).getX());
                assertEquals(descriptions.get(0).getX(), descriptions.get(1).getX());
                int measured = names.stream().mapToInt(text -> text.getFontMetrics(text.getFont()).stringWidth(text.getText()) + 2).max().orElseThrow();
                assertEquals("Name column uses the longest rendered italic name, not padded spaces", measured, names.get(0).getWidth());
                assertTrue(names.stream().allMatch(text -> text.getFont().isItalic() && !text.getText().endsWith(" ")));
                assertTrue(descriptions.stream().noneMatch(text -> text.getFont().isItalic()));
                for (var description : descriptions) {
                    assertTrue(description.getHeight() > description.getFontMetrics(description.getFont()).getHeight());
                    assertTextFits(description);
                    try {
                        double firstY = description.modelToView2D(0).getY();
                        boolean wrapped = false;
                        for (int i = 1; i < description.getDocument().getLength(); i++) {
                            var caret = description.modelToView2D(i);
                            if (caret.getY() > firstY) {
                                assertEquals("Wrapped line starts in the description column", 0, caret.getX(), .01);
                                wrapped = true; break;
                            }
                        }
                        assertTrue(wrapped);
                    } catch (javax.swing.text.BadLocationException e) { throw new AssertionError(e); }
                }
                assertItalicNamesOnly(parameters.get(), names.stream().map(JTextArea::getText).toArray(String[]::new));
            });
        } finally { SwingUtilities.invokeAndWait(() -> panel.get().dispose()); registry.dispose(); }
    }

    private static void assertItalicNamesOnly(JComponent details, String... names) {
        var found = new ArrayList<String>();
        for (var text : components((Container) details, JTextArea.class)) {
            boolean name = text.getAccessibleContext().getAccessibleName().startsWith("Parameter name: ");
            assertEquals(name, text.getFont().isItalic());
            if (name) found.add(text.getText());
        }
        assertEquals(List.of(names), found);
        for (var label : components((Container) details, JLabel.class)) assertFalse(label.getFont().isItalic());
    }
    private static void assertTextFits(JTextArea text) {
        try {
            for (int i = 0; i <= text.getDocument().getLength(); i++) {
                var caret = text.modelToView2D(i); assertNotNull(caret);
                assertTrue("Parameter text must not clip horizontally", caret.getMaxX() <= text.getWidth());
                assertTrue("Parameter text must not clip vertically", caret.getMaxY() <= text.getHeight());
            }
        } catch (javax.swing.text.BadLocationException e) { throw new AssertionError(e); }
    }
    @Test public void rejectsUiLifecycleOffEdt() {
        var panel = new AgentToolsPreferencesPanel();
        assertThrows(IllegalStateException.class, panel::initialise); assertThrows(IllegalStateException.class, panel::dispose);
    }
}
