package org.protege.ai.kit.ui.chat;

import org.protege.ai.kit.chat.agent.ChatConversation;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyEvent;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

public final class OntologyChatPanel extends JPanel implements AutoCloseable {

    private final JTextArea transcript = new JTextArea();
    private final JTextArea input = new JTextArea(3, 40);
    private final JButton send = new JButton("Send");
    private final JButton reset = new JButton("Reset chat");
    private final JLabel status = new JLabel();
    private final ChatController controller;
    private boolean composing;

    public OntologyChatPanel(Function<BooleanSupplier, ChatConversation> conversations) {
        this(conversations, null);
    }

    OntologyChatPanel(Function<BooleanSupplier, ChatConversation> conversations, JButton preferences) {
        requireEdt();
        setLayout(new BorderLayout(8, 8));
        transcript.setEditable(false);
        transcript.setLineWrap(true);
        transcript.setWrapStyleWord(true);
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        input.getAccessibleContext().setAccessibleName("Message");
        input.getAccessibleContext().setAccessibleDescription("Enter to send; Shift+Enter for a new line.");
        transcript.getAccessibleContext().setAccessibleName("Conversation");
        add(new JScrollPane(transcript), BorderLayout.CENTER);
        var actions = new JPanel();
        actions.setLayout(new BoxLayout(actions, BoxLayout.LINE_AXIS));
        if (preferences != null) actions.add(preferences);
        actions.add(Box.createHorizontalGlue());
        actions.add(reset);
        actions.add(Box.createHorizontalStrut(8));
        actions.add(send);
        var compose = new JPanel(new BorderLayout(4, 4));
        status.setVisible(false);
        compose.add(status, BorderLayout.NORTH);
        compose.add(new PromptScrollPane(input), BorderLayout.CENTER);
        compose.add(actions, BorderLayout.SOUTH);
        add(compose, BorderLayout.SOUTH);
        controller = new ChatController(conversations, this::update, SwingUtilities::invokeLater, Duration.ofSeconds(90));
        var submit = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { submit(); }
        };
        send.addActionListener(submit);
        input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "send-message");
        input.getActionMap().put("send-message", submit);
        input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK), "insert-break");
        // Input methods normally consume their confirmation key before Swing bindings run.
        // Also guard the action while an input method reports uncommitted text.
        input.addInputMethodListener(new InputMethodListener() {
            @Override public void inputMethodTextChanged(InputMethodEvent event) {
                var text = event.getText();
                composing = text != null && text.getEndIndex() - text.getBeginIndex() > event.getCommittedCharacterCount();
            }
            @Override public void caretPositionChanged(InputMethodEvent event) {}
        });
        reset.addActionListener(event -> {
            input.setText("");
            controller.reset("Conversation cleared.");
        });
    }

    private void submit() {
        if (!composing && send.isEnabled() && input.isEnabled() && controller.send(input.getText())) {
            input.setText("");
            // The controller also guards queued/repeated actions before its EDT update arrives.
            send.setEnabled(false);
            input.setEnabled(false);
        }
    }

    private void update(ChatController.Update update) {
        requireEdt();
        switch (update.kind()) {
            case USER -> transcript.append("You: " + update.text() + "\n\n");
            case ASSISTANT -> transcript.append("Assistant: " + update.text() + "\n\n");
            case ERROR -> transcript.append("Error: " + update.text() + "\n\n");
            case RESET -> transcript.setText("");
        }
        send.setEnabled(!update.busy());
        input.setEnabled(!update.busy());
        status.setText(update.busy()
                ? "Working..."
                : update.kind() == ChatController.Kind.ERROR || update.kind() == ChatController.Kind.RESET
                    ? update.text() : "");
        status.setVisible(!status.getText().isBlank());
        transcript.setCaretPosition(transcript.getDocument().getLength());
    }

    public void ontologyChanged() {
        requireEdt();
        input.setText("");
        controller.reset("");
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Chat UI must run on the event dispatch thread");
        }
    }

    @Override public void close() {
        requireEdt();
        controller.close();
        send.setEnabled(false); reset.setEnabled(false); input.setEnabled(false);
        status.setText("Closed");
        status.setVisible(true);
    }
}
