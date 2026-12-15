package org.protege.ai.kit.ui.chat;

import org.protege.ai.kit.chat.agent.ChatConversation;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Swing-only presentation. Model/session assembly is supplied by the plugin boundary. */
public final class OntologyChatPanel extends JPanel implements AutoCloseable {
    private final JTextArea transcript = new JTextArea();
    private final JTextArea input = new JTextArea(3, 40);
    private final JButton send = new JButton("Send");
    private final JButton reset = new JButton("Reset conversation");
    private final JLabel status = new JLabel("Ready");
    private final ChatController controller;

    public OntologyChatPanel(Function<BooleanSupplier, ChatConversation> conversations) {
        requireEdt();
        setLayout(new BorderLayout(8, 8));
        transcript.setEditable(false);
        transcript.setLineWrap(true);
        transcript.setWrapStyleWord(true);
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        add(new JScrollPane(transcript), BorderLayout.CENTER);
        var actions = new JPanel(new FlowLayout(FlowLayout.LEADING));
        actions.add(send); actions.add(reset); actions.add(status);
        var compose = new JPanel(new BorderLayout(4, 4));
        compose.add(new JScrollPane(input), BorderLayout.CENTER);
        compose.add(actions, BorderLayout.SOUTH);
        add(compose, BorderLayout.SOUTH);
        controller = new ChatController(conversations, this::update, SwingUtilities::invokeLater, Duration.ofSeconds(90));
        send.addActionListener(event -> {
            if (controller.send(input.getText())) input.setText("");
        });
        reset.addActionListener(event -> controller.reset("Conversation cleared."));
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
        status.setText(update.busy() ? "Working…" : update.kind() == ChatController.Kind.ERROR || update.kind() == ChatController.Kind.RESET
                ? update.text() : "Ready");
        transcript.setCaretPosition(transcript.getDocument().getLength());
    }

    public void ontologyChanged() {
        requireEdt();
        controller.reset("Active ontology changed; conversation cleared.");
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Chat UI must run on the event dispatch thread");
    }

    @Override public void close() {
        requireEdt();
        controller.close();
        send.setEnabled(false); reset.setEnabled(false); input.setEnabled(false);
        status.setText("Closed");
    }
}
