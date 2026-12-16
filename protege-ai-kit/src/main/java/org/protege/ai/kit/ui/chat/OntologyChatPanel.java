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
    private final BooleanSupplier ontologyAvailable;
    private final Action submitAction;
    private boolean composing;
    private boolean hasConversation;
    private boolean closed;

    public OntologyChatPanel(Function<BooleanSupplier, ChatConversation> conversations) {
        this(conversations, null);
    }

    OntologyChatPanel(Function<BooleanSupplier, ChatConversation> conversations, JButton preferences) {
        this(conversations, preferences, () -> true);
    }

    OntologyChatPanel(Function<BooleanSupplier, ChatConversation> conversations, JButton preferences,
                      BooleanSupplier ontologyAvailable) {
        requireEdt();
        this.ontologyAvailable = java.util.Objects.requireNonNull(ontologyAvailable);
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
        submitAction = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { submit(); }
        };
        send.addActionListener(submitAction);
        input.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "send-message");
        input.getActionMap().put("send-message", submitAction);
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
            if (closed || !hasConversation) return;
            input.setText("");
            hasConversation = false;
            controller.reset("Conversation cleared.");
            refreshControls(false);
        });
        refreshControls(false);
    }

    private void submit() {
        if (!ontologyAvailable.getAsBoolean()) {
            refreshControls(controller.isBusy());
            return;
        }
        if (!closed && !composing && send.isEnabled() && input.isEnabled() && controller.send(input.getText())) {
            input.setText("");
            hasConversation = true;
            // The controller also guards queued/repeated actions before its EDT update arrives.
            refreshControls(true);
        }
    }

    private void refreshControls(boolean busy) {
        boolean available = !closed && ontologyAvailable.getAsBoolean();
        submitAction.setEnabled(available && !busy);
        send.setEnabled(available && !busy);
        input.setEnabled(available && !busy);
        reset.setEnabled(available && hasConversation);
        if (!closed && !available) {
            status.setText("Open an ontology to start chatting.");
            status.setVisible(true);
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
        hasConversation = update.kind() != ChatController.Kind.RESET;
        status.setText(update.busy()
                ? "Working..."
                : update.kind() == ChatController.Kind.ERROR || update.kind() == ChatController.Kind.RESET
                    ? update.text() : "");
        status.setVisible(!status.getText().isBlank());
        refreshControls(update.busy());
        transcript.setCaretPosition(transcript.getDocument().getLength());
    }

    public void ontologyChanged() {
        requireEdt();
        input.setText("");
        hasConversation = false;
        controller.reset("");
        refreshControls(false);
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Chat UI must run on the event dispatch thread");
        }
    }

    @Override public void close() {
        requireEdt();
        closed = true;
        controller.close();
        refreshControls(false);
        status.setText("Closed");
        status.setVisible(true);
    }
}
