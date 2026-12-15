package org.protege.ai.kit.connection.openai;

import org.protege.ai.kit.model.ModelConnection;

import java.util.concurrent.CancellationException;

/** Explicit one-request probe. Has no tool registry, ontology, conversation memory or preferences dependency. */
public final class OpenAiConnectionTester {
    private OpenAiConnectionTester() {}

    public static void test(ModelConnection connection) {
        checkInterrupted();
        try (var client = new OpenAiModelClient(connection)) {
            String answer = client.model().chat("Reply only OK.");
            checkInterrupted();
            if (answer == null || answer.isBlank()) throw new IllegalStateException("The model returned no text.");
            // Do not expose remote text, even on success: it can contain sensitive data.
        }
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException("Connection test cancelled.");
    }
}
