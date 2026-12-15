package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import org.protege.ai.kit.chat.agent.ChatConversation;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class OntologyChatPanelTest {
    private static <T extends Component> List<T> components(Container parent, Class<T> type) {
        var result = new ArrayList<T>();
        for (var component : parent.getComponents()) {
            if (type.isInstance(component)) result.add(type.cast(component));
            if (component instanceof Container child) result.addAll(components(child, type));
        }
        return result;
    }

    @Test public void sendResetAndDisposeUseExecutableSwingControls() throws Exception {
        var panel = new AtomicReference<OntologyChatPanel>();
        var answered = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            var view = new OntologyChatPanel(guard -> new ChatConversation() {
                public String reply(String message) {
                    assertFalse(SwingUtilities.isEventDispatchThread());
                    return "<entity label> " + message;
                }
                public void close() {}
            });
            panel.set(view);
            var areas = components(view, JTextArea.class);
            var transcript = areas.stream().filter(area -> !area.isEditable()).findFirst().orElseThrow();
            var input = areas.stream().filter(JTextArea::isEditable).findFirst().orElseThrow();
            transcript.getDocument().addDocumentListener(new DocumentListener() {
                private void changed() {
                    assertTrue(SwingUtilities.isEventDispatchThread());
                    if (transcript.getText().contains("Assistant:")) answered.countDown();
                }
                public void insertUpdate(DocumentEvent e) { changed(); }
                public void removeUpdate(DocumentEvent e) { changed(); }
                public void changedUpdate(DocumentEvent e) { changed(); }
            });
            input.setText("find Shared");
            components(view, JButton.class).stream().filter(button -> button.getText().equals("Send")).findFirst().orElseThrow().doClick();
        });
        try {
            assertTrue(answered.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {
                var transcript = components(panel.get(), JTextArea.class).stream().filter(area -> !area.isEditable()).findFirst().orElseThrow();
                assertTrue(transcript.getText().contains("You: find Shared"));
                assertTrue(transcript.getText().contains("Assistant: <entity label> find Shared"));
                components(panel.get(), JButton.class).stream().filter(button -> button.getText().equals("Reset conversation")).findFirst().orElseThrow().doClick();
            });
            SwingUtilities.invokeAndWait(() -> {
                var transcript = components(panel.get(), JTextArea.class).stream().filter(area -> !area.isEditable()).findFirst().orElseThrow();
                assertEquals("", transcript.getText());
                panel.get().ontologyChanged();
            });
            SwingUtilities.invokeAndWait(() -> {
                panel.get().close();
                assertTrue(components(panel.get(), JButton.class).stream()
                        .filter(button -> button.getText().equals("Send") || button.getText().equals("Reset conversation"))
                        .noneMatch(Component::isEnabled));
                assertFalse(components(panel.get(), JTextArea.class).stream().filter(JTextArea::isEditable).findFirst().orElseThrow().isEnabled());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> panel.get().close());
        }
    }
}
