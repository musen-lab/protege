package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import org.protege.ai.kit.chat.agent.ChatConversation;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.KeyEvent;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class ChatComposerTest {
    private static <T extends Component> List<T> find(Container root, Class<T> type) {
        var result = new ArrayList<T>();
        for (var child : root.getComponents()) {
            if (type.isInstance(child)) result.add(type.cast(child));
            if (child instanceof Container container) result.addAll(find(container, type));
        }
        return result;
    }

    private static JTextArea input(OntologyChatPanel panel) {
        return find(panel, JTextArea.class).stream().filter(JTextArea::isEditable).findFirst().orElseThrow();
    }

    private static JButton button(OntologyChatPanel panel, String label) {
        return find(panel, JButton.class).stream().filter(b -> label.equals(b.getText())).findFirst().orElseThrow();
    }

    private static void key(JTextArea input, int modifiers) {
        var binding = input.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, modifiers));
        assertNotNull(binding);
        var action = input.getActionMap().get(binding);
        assertNotNull(action);
        action.actionPerformed(new ActionEvent(input, ActionEvent.ACTION_PERFORMED, binding.toString()));
    }

    private static void layout(Container root) {
        root.doLayout();
        for (var child : root.getComponents()) if (child instanceof Container container) layout(container);
    }

    private static void size(OntologyChatPanel panel, int width) {
        panel.setSize(width, 600);
        // Settle the BorderLayout, scroll viewport width and dependent wrapped-text height.
        for (int i = 0; i < 5; i++) layout(panel);
    }

    private static void composition(JTextArea input, String text, int committed) {
        var event = new InputMethodEvent(input, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                new AttributedString(text).getIterator(), committed, null, null);
        for (var listener : input.getInputMethodListeners()) listener.inputMethodTextChanged(event);
    }

    @Test public void bottomRowHasNativeButtonsFlexibleGapAndAccessibleComposer() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var opened = new AtomicInteger();
            var preferences = new JButton("Connection preferences...");
            preferences.addActionListener(event -> opened.incrementAndGet());
            try (var panel = new OntologyChatPanel(guard -> { throw new AssertionError("No automatic request"); }, preferences)) {
                size(panel, 850);
                assertEquals(List.of("Connection preferences...", "Reset chat", "Send"),
                        find(panel, JButton.class).stream().map(JButton::getText).filter(text -> !text.isEmpty()).toList());
                var reset = button(panel, "Reset chat");
                var send = button(panel, "Send");
                assertSame(preferences.getParent(), send.getParent());
                assertTrue(preferences.getParent().getLayout() instanceof BoxLayout);
                assertEquals(0, preferences.getX());
                assertEquals(send.getParent().getWidth(), send.getX() + send.getWidth());
                assertTrue(reset.getX() - preferences.getX() - preferences.getWidth() > 100);
                assertTrue(reset.getX() < send.getX());
                assertEquals(preferences.getY(), send.getY());
                assertTrue(SwingUtilities.convertPoint(send.getParent(), send.getLocation(), panel).y > 500);
                assertEquals(new JButton().getFont(), send.getFont());
                assertEquals(new JTextArea().getFont(), input(panel).getFont());
                assertEquals("Message", input(panel).getAccessibleContext().getAccessibleName());
                assertTrue(find(panel, JLabel.class).stream().noneMatch(l -> "Ready".equals(l.getText())));
                preferences.doClick();
                assertEquals(1, opened.get());
            }
        });
    }

    @Test public void enterAndSendShareGuardsShiftEnterInsertsNewlineAndCompositionCannotSend() throws Exception {
        var panel = new AtomicReference<OntologyChatPanel>();
        var calls = new AtomicInteger();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            panel.set(new OntologyChatPanel(guard -> new ChatConversation() {
                public String reply(String message) {
                    assertEquals("first\nsecond", message);
                    calls.incrementAndGet();
                    entered.countDown();
                    try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    return "answer";
                }
                public void close() {}
            }));
            var view = panel.get();
            var input = input(view);
            button(view, "Send").addPropertyChangeListener("enabled", event -> {
                if (Boolean.TRUE.equals(event.getNewValue())) finished.countDown();
            });
            input.setText("  \n ");
            key(input, 0);
            assertEquals("  \n ", input.getText());
            assertEquals(0, calls.get());
            input.setText("first"); input.setCaretPosition(input.getText().length());
            key(input, KeyEvent.SHIFT_DOWN_MASK);
            assertEquals("first\n", input.getText());
            input.append("second");
            input.setEnabled(false); key(input, 0); input.setEnabled(true);
            assertEquals("first\nsecond", input.getText());
            composition(input, "仮", 0);
            key(input, 0); button(view, "Send").doClick();
            assertEquals("first\nsecond", input.getText());
            assertEquals(0, calls.get());
            composition(input, "仮", 1);
            key(input, 0);
            assertEquals("", input.getText()); // No Enter newline, accepted exactly once.
            input.setText("must not send while busy");
            key(input, 0); button(view, "Send").doClick();
        });
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(1, calls.get());
                assertTrue(find(panel.get(), JLabel.class).stream().anyMatch(l -> l.isVisible() && "Working...".equals(l.getText())));
                assertFalse(input(panel.get()).isEnabled());
                key(input(panel.get()), 0);
                assertEquals("must not send while busy", input(panel.get()).getText());
            });
            release.countDown();
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(1, calls.get());
                assertTrue(find(panel.get(), JLabel.class).stream().noneMatch(l -> l.isVisible() && "Ready".equals(l.getText())));
                panel.get().close();
                key(input(panel.get()), 0);
                assertEquals(1, calls.get());
            });
        } finally { release.countDown(); SwingUtilities.invokeAndWait(() -> panel.get().close()); }
    }

    @Test public void composerGrowsShrinksWrapsOnPasteAndResizeAndScrollsBeyondCap() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (var panel = new OntologyChatPanel(guard -> { throw new AssertionError("No implicit request"); })) {
                var input = input(panel);
                var scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, input);
                size(panel, 850);
                int minimum = scroll.getHeight();
                input.append("one\ntwo\nthree\nfour\nfive");
                size(panel, 850);
                assertTrue(scroll.getHeight() > minimum);
                input.replaceRange("", 0, input.getDocument().getLength());
                size(panel, 850);
                assertEquals(minimum, scroll.getHeight());
                input.replaceSelection("wrapped pasted prompt words ".repeat(20));
                size(panel, 1000);
                int wide = scroll.getHeight();
                size(panel, 450);
                assertTrue("Narrowing must grow wrapped content", scroll.getHeight() > wide);
                int narrow = scroll.getHeight();
                size(panel, 1000);
                assertEquals(wide, scroll.getHeight());
                input.setText("line\n".repeat(60));
                size(panel, 450);
                int cap = scroll.getHeight();
                int line = input.getFontMetrics(input.getFont()).getHeight();
                assertTrue(cap <= minimum + 5 * line);
                assertTrue(cap >= narrow);
                assertTrue(scroll.getVerticalScrollBar().isVisible());
                assertTrue(scroll.getViewport().getViewSize().height > scroll.getViewport().getExtentSize().height);
                assertEquals(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER, scroll.getHorizontalScrollBarPolicy());
                input.append("line\n".repeat(60));
                size(panel, 450);
                assertEquals(cap, scroll.getHeight());
                assertTrue(find(panel, JTextArea.class).stream().filter(t -> !t.isEditable()).findFirst().orElseThrow().getHeight() > 200);
                assertFalse("Draft alone is not a conversation", button(panel, "Reset chat").isEnabled());
                button(panel, "Reset chat").doClick();
                assertFalse(input.getText().isEmpty());
                panel.ontologyChanged();
                size(panel, 450);
                assertEquals("", input.getText());
                assertEquals(minimum, scroll.getHeight());
                input.setText("line\n".repeat(30));
                size(panel, 450);
                panel.ontologyChanged();
                size(panel, 450);
                assertEquals(minimum, scroll.getHeight());
            }
        });
    }

    @Test public void successfulSendShrinksComposerAndOntologyChangeStillClearsAndClosesSession() throws Exception {
        var panel = new AtomicReference<OntologyChatPanel>();
        var closed = new AtomicInteger();
        var answered = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            panel.set(new OntologyChatPanel(guard -> new ChatConversation() {
                public String reply(String message) { return "visible answer"; }
                public void close() { closed.incrementAndGet(); }
            }));
            var view = panel.get();
            button(view, "Send").addPropertyChangeListener("enabled", event -> {
                if (Boolean.TRUE.equals(event.getNewValue())) answered.countDown();
            });
            var input = input(view);
            size(view, 800);
            int minimum = input.getParent().getParent().getHeight();
            input.setText("message\n".repeat(20));
            size(view, 800);
            assertTrue(input.getParent().getParent().getHeight() > minimum);
            button(view, "Send").doClick();
            size(view, 800);
            assertEquals(minimum, input.getParent().getParent().getHeight());
        });
        try {
            assertTrue(answered.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(find(panel.get(), JTextArea.class).getFirst().getText().contains("visible answer"));
                panel.get().ontologyChanged();
            });
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(1, closed.get());
                assertEquals("", find(panel.get(), JTextArea.class).getFirst().getText());
                assertTrue(find(panel.get(), JLabel.class).stream().noneMatch(l -> l.isVisible() && l.getText().contains("ontology")));
                assertTrue(button(panel.get(), "Send").isEnabled());
            });
        } finally { SwingUtilities.invokeAndWait(() -> panel.get().close()); }
    }
}
