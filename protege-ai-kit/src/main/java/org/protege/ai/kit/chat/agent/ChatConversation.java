package org.protege.ai.kit.chat.agent;

public interface ChatConversation extends AutoCloseable {

    String reply(String message);

    @Override
    void close();
}
