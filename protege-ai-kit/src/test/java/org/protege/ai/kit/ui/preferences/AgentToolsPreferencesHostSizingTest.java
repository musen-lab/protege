package org.protege.ai.kit.ui.preferences;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.protege.ai.kit.tools.FindEntitiesTool;
import org.protege.editor.core.ui.preferences.PreferencesDialogPanel;
import org.protege.editor.core.ui.preferences.PreferencesLayoutPanel;
import org.protege.editor.core.ui.preferences.PreferencesPanel;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.beans.PropertyChangeListener;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Exercises the tab/outer-scroll containment from PreferencesDialogPanel, not a directly sized plugin. */
public class AgentToolsPreferencesHostSizingTest {
    private static final String DESCRIPTION = "Literal <parameter> & readable description that must remain inside the host viewport. "
            + "A wrapped continuation must start beneath its description, not beneath the italic name. "
            + "A wrapped continuation must start beneath its description, not beneath the italic name. "
            + "A wrapped continuation must start beneath its description, not beneath the italic name.";
    public record Arguments(@JsonPropertyDescription(DESCRIPTION) String wideParameterName,
                            @JsonPropertyDescription(DESCRIPTION) String prmNm) {}
    private static final class Fixture implements AgentTool<Arguments> {
        @Override public String getName() { return "widthFixture"; }
        @Override public String getDescription() { return "A loaded tool with two long parameter descriptions for host sizing."; }
        @Override public Class<Arguments> getInputType() { return Arguments.class; }
        @Override public String execute(Arguments arguments) { throw new AssertionError("Never execute from preferences"); }
    }
    private record Host(JPanel root, JScrollPane outer) {
        void resize(int width, int height) {
            root.setSize(width, height);
            for (int i = 0; i < 12; i++) layout(root);
        }
    }
    private static Host host(JComponent view, int width, int height) {
        // Exact reload() containment and border, without screen Toolkit/OSGi discovery or a real dialog.
        var outer = new JScrollPane(view);
        outer.setBorder(new EmptyBorder(0, 0, 0, 0));
        var tabs = new JTabbedPane();
        tabs.addTab("Agent tools", outer);
        var root = new JPanel(new BorderLayout());
        root.add(tabs);
        var host = new Host(root, outer);
        host.resize(width, height);
        return host;
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    private static <T> List<T> components(Container root, Class<T> type) { return AgentToolsPreferencesPanelTest.components(root, type); }
    private static AgentToolsPreferencesPanel panel(AgentToolRegistry registry) {
        var panel = new AgentToolsPreferencesPanel();
        panel.setup(AgentToolsPreferencesPanel.LABEL, AgentToolsPreferencesPanelTest.editor(registry));
        panel.initialise();
        return panel;
    }
    private static JScrollPane inner(AgentToolsPreferencesPanel panel) { return components(panel, JScrollPane.class).getFirst(); }
    private static JTable table(AgentToolsPreferencesPanel panel) { return components(panel, JTable.class).getFirst(); }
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
    private static void assertFits(Host host, AgentToolsPreferencesPanel panel) {
        var outer = host.outer(); var inner = inner(panel); var table = table(panel);
        assertFalse("No outer horizontal scrollbar", outer.getHorizontalScrollBar().isVisible());
        assertFalse("The inner table scroller owns vertical overflow", outer.getVerticalScrollBar().isVisible());
        assertEquals(outer.getViewport().getExtentSize(), outer.getViewport().getViewSize());
        assertEquals(0, outer.getViewport().getViewPosition().x);
        assertTrue("Compact panel minimum does not force a wider viewport", panel.getMinimumSize().width <= outer.getViewport().getExtentSize().width);
        assertTrue(panel.getMinimumSize().height <= outer.getViewport().getExtentSize().height);
        assertFalse(inner.getHorizontalScrollBar().isVisible());
        assertEquals(inner.getViewport().getExtentSize().width, table.getWidth());
        assertEquals(table.getWidth(), Collections.list(table.getColumnModel().getColumns()).stream().mapToInt(column -> column.getWidth()).sum());
        assertTrue(table.getCellRect(0, 2, true).getMaxX() <= inner.getViewport().getExtentSize().width);
        var right = SwingUtilities.convertPoint(inner.getParent(), inner.getX() + inner.getWidth(), inner.getY(), panel);
        assertTrue("The complete inner table is inside the plugin panel", right.x <= panel.getWidth());
    }
    private static <I extends Record> AgentToolPlugin<I> source(AgentTool<I> tool) throws Exception {
        @SuppressWarnings("unchecked") var source = (AgentToolPlugin<I>) mock(AgentToolPlugin.class);
        when(source.getId()).thenReturn(tool.getName()); when(source.newInstance()).thenReturn(tool); return source;
    }

    /** Same containment/contents, with only the outer view's width-tracking contract switched. */
    private static final class WidthProbe extends JPanel implements Scrollable {
        private boolean trackWidth;
        WidthProbe(AgentToolsPreferencesPanel panel) { super(new BorderLayout()); add(panel); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public boolean getScrollableTracksViewportWidth() { return trackWidth; }
        @Override public boolean getScrollableTracksViewportHeight() { return true; }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return 100; }
    }

    @Test public void boundedCounterfactualDistinguishesPreferredWidthFromTheOuterViewportContract() throws Exception {
        var registry = new AgentToolRegistry(List.of());
        try {
            SwingUtilities.invokeAndWait(() -> {
                var panel = panel(registry);
                inner(panel).setPreferredSize(new Dimension(850, 380)); // Reproduce the superseded width.
                var probe = new WidthProbe(panel);
                var host = host(probe, PreferencesDialogPanel.DIALOG_DEFAULT_WIDTH, PreferencesDialogPanel.DIALOG_DEFAULT_HEIGHT);
                assertTrue("Old non-tracking contract overflows the real outer viewport", host.outer().getHorizontalScrollBar().isVisible());
                assertTrue(probe.getPreferredSize().width > host.outer().getViewport().getExtentSize().width);
                assertTrue("Minimum width is already compact; preferred width is the pressure", probe.getMinimumSize().width < host.outer().getViewport().getExtentSize().width);
                probe.trackWidth = true;
                host.resize(850, 600);
                assertFalse("Changing only width tracking removes overflow", host.outer().getHorizontalScrollBar().isVisible());
                host.resize(640, 420);
                assertFalse(host.outer().getHorizontalScrollBar().isVisible());
                assertEquals(host.outer().getViewport().getExtentSize().width, probe.getWidth());
                probe.trackWidth = false;
                inner(panel).setPreferredSize(new Dimension(650, 360));
                host.resize(850, 600);
                assertFalse("Width reduction alone masks overflow at the normal size", host.outer().getHorizontalScrollBar().isVisible());
                host.resize(640, 420);
                assertTrue("Width reduction alone still fails a narrower host", host.outer().getHorizontalScrollBar().isVisible());
                panel.dispose();
            });
        } finally { registry.dispose(); }
    }

    @Test public void installedPluginsSizingReferenceExplainsNormalSuccessAndNarrowFailure() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            // Match PluginPreferencesPanel's Installed plugins sizing path. The real table model requires
            // OSGi bundles; empty data do not affect the explicit 500x300 scroll preference or group layout.
            var reference = new PreferencesPanel() {
                @Override public void initialise() {}
                @Override public void applyChanges() {}
                @Override public void dispose() {}
            };
            reference.setup("Plugins sizing reference", null);
            reference.setLayout(new BorderLayout());
            var group = new PreferencesLayoutPanel();
            group.addGroup("Installed plugins");
            var scroll = new JScrollPane(new JTable(0, 3));
            scroll.setPreferredSize(new Dimension(500, 300));
            group.addGroupComponent(scroll);
            reference.add(group, BorderLayout.NORTH);
            var host = host(reference, PreferencesDialogPanel.DIALOG_DEFAULT_WIDTH, PreferencesDialogPanel.DIALOG_DEFAULT_HEIGHT);
            assertFalse(host.outer().getHorizontalScrollBar().isVisible());
            host.resize(640, 420);
            assertTrue("The fixed reference group also needs outer scrolling at narrow sizes; do not copy its minimum-width constraint", host.outer().getHorizontalScrollBar().isVisible());
        });
    }

    @Test public void actualPreferencesHostFitsNormalNarrowAndResizedViewsWithExpandedParameters() throws Exception {
        var mapper = ToolJsonConfiguration.createJsonMapper();
        var builtin = new FindEntitiesTool(() -> { throw new AssertionError("No ontology query"); }, new ToolJsonCodec(mapper.reader(), mapper.writer()));
        var registry = new AgentToolRegistry(List.of(source(builtin), source(new Fixture())));
        var panel = new AtomicReference<AgentToolsPreferencesPanel>(); var host = new AtomicReference<Host>(); var detail = new AtomicReference<JComponent>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.set(panel(registry));
                host.set(host(panel.get(), PreferencesDialogPanel.DIALOG_DEFAULT_WIDTH, PreferencesDialogPanel.DIALOG_DEFAULT_HEIGHT));
                assertFits(host.get(), panel.get());
                assertTrue("Moderate preferred width fits the normal host", panel.get().getPreferredSize().width < PreferencesDialogPanel.DIALOG_DEFAULT_WIDTH);
                host.get().resize(640, 420); assertFits(host.get(), panel.get());
                var table = table(panel.get());
                assertTrue(table.editCellAt(1, 1)); ((JToggleButton) table.getEditorComponent()).doClick(0);
                detail.set(details(table, 1));
            });
            var ready = new CountDownLatch(1);
            PropertyChangeListener listener = event -> { if (detail.get().getAccessibleContext().getAccessibleDescription().contains("wideParameterName:")) ready.countDown(); };
            SwingUtilities.invokeAndWait(() -> {
                detail.get().getAccessibleContext().addPropertyChangeListener(listener);
                if (detail.get().getAccessibleContext().getAccessibleDescription().contains("wideParameterName:")) ready.countDown();
            });
            try { assertTrue(ready.await(10, TimeUnit.SECONDS)); }
            finally { SwingUtilities.invokeAndWait(() -> detail.get().getAccessibleContext().removePropertyChangeListener(listener)); }
            SwingUtilities.invokeAndWait(() -> {
                for (int width : new int[]{850, 640, 720, 850}) {
                    host.get().resize(width, width == 850 ? 600 : 420);
                    assertFits(host.get(), panel.get());
                    var table = table(panel.get());
                    assertEquals(true, table.getValueAt(1, 1));
                    assertTrue(details(table, 1).isVisible());
                    descriptionCell(table, 1);
                    for (var text : components((Container) detail.get(), JTextArea.class)) {
                        try {
                            for (int i = 0; i <= text.getDocument().getLength(); i++) {
                                var caret = text.modelToView2D(i); assertNotNull(caret);
                                assertTrue("Rendered parameter stays inside its column", caret.getMaxX() <= text.getWidth());
                                assertTrue("Rendered parameter stays inside its measured row height", caret.getMaxY() <= text.getHeight());
                            }
                        } catch (javax.swing.text.BadLocationException e) { throw new AssertionError(e); }
                    }
                    if (width == 640) assertTrue("Narrow expanded content scrolls inside the tool table", inner(panel.get()).getVerticalScrollBar().isVisible());
                }
                var table = table(panel.get());
                assertTrue(table.editCellAt(1, 1)); ((JToggleButton) table.getEditorComponent()).doClick(0);
                host.get().resize(640, 420); assertFits(host.get(), panel.get());
                assertEquals(false, table.getValueAt(1, 1));
            });
        } finally { SwingUtilities.invokeAndWait(() -> panel.get().dispose()); registry.dispose(); }
    }
}
