package org.protege.ai.kit.ui.preferences;

import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolServices;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.editor.core.ui.preferences.PreferencesPanel;
import org.protege.editor.owl.OWLEditorKit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.function.Supplier;

/** Read-only browser of the tools already loaded for the current ontology window. */
public final class AgentToolsPreferencesPanel extends PreferencesPanel implements Scrollable {

    public static final String LABEL = "Agent tools";
    private static final Logger logger = LoggerFactory.getLogger(AgentToolsPreferencesPanel.class);
    private final Supplier<AgentToolInputContractFactory> contracts;
    private AgentToolsTable table;

    public AgentToolsPreferencesPanel() {
        this(() -> new AgentToolInputContractFactory(ToolJsonConfiguration.createJsonMapper()));
    }

    AgentToolsPreferencesPanel(Supplier<AgentToolInputContractFactory> contracts) {
        this.contracts = contracts;
    }

    @Override
    public void initialise() {
        requireEdt();
        var tools = new ArrayList<AgentToolsTable.ToolMetadata>();
        String message = "";
        if (!(getEditorKit() instanceof OWLEditorKit editorKit)) {
            message = "Agent tools are available in an ontology window.";
        } else {
            try {
                var registry = AgentToolServices.getRegistry(editorKit);
                for (String name : registry.listTools()) {
                    registry.findTool(name).ifPresent(tool -> tools.add(
                            new AgentToolsTable.ToolMetadata(name, tool.getDescription(), tool.getInputType())));
                }
                if (tools.isEmpty()) message = "No tools are registered for this window.";
            } catch (IllegalStateException e) {
                logger.warn("Cannot display the window's agent tools", e);
                message = "The agent tool registry is not available for this window.";
            }
        }
        table = new AgentToolsTable(tools, contracts);
        var scroll = new JScrollPane(table);
        scroll.setColumnHeaderView(table.getTableHeader());
        scroll.setPreferredSize(new Dimension(650, 360));
        scroll.getViewport().setBackground(table.getBackground());
        // Keep native preferences group typography/insets, but let the browser use all available space.
        setLayout(new BorderLayout());
        var layout = new JPanel(new GridBagLayout());
        layout.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        var label = new JLabel("Installed tools");
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        label.setLabelFor(table);
        layout.add(label, new GridBagConstraints(0, 0, 1, 1, 0, 0,
                GridBagConstraints.NORTHWEST, GridBagConstraints.NONE, new Insets(0, 0, 0, 10), 0, 0));
        layout.add(scroll, new GridBagConstraints(1, 0, 1, 1, 1, 1,
                GridBagConstraints.NORTHWEST, GridBagConstraints.BOTH, new Insets(0, 0, 0, 0), 0, 0));
        if (!message.isEmpty()) {
            layout.add(new JLabel(message), new GridBagConstraints(1, 1, 1, 1, 1, 0,
                    GridBagConstraints.NORTHWEST, GridBagConstraints.HORIZONTAL, new Insets(6, 0, 0, 0), 0, 0));
        }
        add(layout, BorderLayout.CENTER);
    }

    @Override public void applyChanges() { /* No settings: this panel only reads metadata. */ }

    @Override public void dispose() {
        requireEdt();
        if (table != null) table.dispose();
        removeAll();
    }

    // PreferencesDialogPanel wraps every plugin in another JScrollPane. The table's own scroller
    // must own overflow; otherwise that outer viewport retains this panel's larger preferred width.
    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return true; }
    @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 16; }
    @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
        return Math.max(16, (orientation == SwingConstants.HORIZONTAL ? visible.width : visible.height) - 16);
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Agent tools preferences must be accessed on the EDT");
        }
    }
}
