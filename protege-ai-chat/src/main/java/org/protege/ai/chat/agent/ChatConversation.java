package org.protege.ai.chat.agent;

/** One conversation; closing invalidates it and clears owned memory without closing shared services. */
public interface ChatConversation extends AutoCloseable {
    String reply(String message);
    @Override void close();
}
