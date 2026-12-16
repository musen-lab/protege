package org.protege.ai.kit.ui.chat;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.View;
import java.awt.Dimension;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

/** Sizes the composer to its laid-out text, keeping long prompts internally scrollable. */
final class PromptScrollPane extends JScrollPane {
    private static final int MIN_ROWS = 3;
    private static final int MAX_ROWS = 8;
    private final JTextArea input;

    PromptScrollPane(JTextArea input) {
        super(input, VERTICAL_SCROLLBAR_AS_NEEDED, HORIZONTAL_SCROLLBAR_NEVER);
        this.input = input;
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { refreshHeight(); }
            public void removeUpdate(DocumentEvent event) { refreshHeight(); }
            public void changedUpdate(DocumentEvent event) { refreshHeight(); }
        });
        getViewport().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { refreshHeight(); }
        });
        input.addPropertyChangeListener("font", event -> refreshHeight());
    }

    private void refreshHeight() {
        revalidate();
        if (getParent() != null) getParent().revalidate();
    }

    @Override public Dimension getPreferredSize() {
        var size = super.getPreferredSize();
        if (input == null) return size; // JScrollPane construction may ask for sizing.
        int width = getViewport().getExtentSize().width;
        if (width <= 0) width = input.getPreferredScrollableViewportSize().width;
        var padding = input.getInsets();
        View view = input.getUI().getRootView(input);
        view.setSize(Math.max(1, width - padding.left - padding.right), Integer.MAX_VALUE);
        int lineHeight = input.getFontMetrics(input.getFont()).getHeight();
        int textHeight = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
        var border = getInsets();
        // The default viewport border is empty; include custom native-LAF border insets as well.
        int extra = border.top + border.bottom + padding.top + padding.bottom;
        if (getViewportBorder() != null) {
            var insets = getViewportBorder().getBorderInsets(this);
            extra += insets.top + insets.bottom;
        }
        size.height = Math.max(MIN_ROWS * lineHeight, Math.min(MAX_ROWS * lineHeight, textHeight)) + extra;
        return size;
    }
}
