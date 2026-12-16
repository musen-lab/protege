package org.protege.ai.kit.langchain.client;

import dev.langchain4j.model.chat.ChatModel;

public interface ModelClient extends AutoCloseable {

    ChatModel model();

    @Override
    void close();
}
