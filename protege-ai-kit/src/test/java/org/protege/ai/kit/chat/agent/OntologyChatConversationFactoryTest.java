package org.protege.ai.kit.chat.agent;

import org.junit.Test;
import org.protege.ai.api.ToolRegistry;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.langchain.client.OpenAiModelClient;
import org.protege.ai.kit.chat.LocalModelServer;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class OntologyChatConversationFactoryTest {
    private static ToolRegistry emptyRegistry() {
        var registry = mock(ToolRegistry.class);
        when(registry.listTools()).thenReturn(List.of());
        return registry;
    }
    private static ModelConnection connection(LocalModelServer server) {
        return new ModelConnection(server.origin() + "/v1", "local-model", 5, null, null);
    }

    @Test public void constructorIsPrivateAndFactoryOwnsPreparedResourcesWithoutAnEagerRequest() throws Exception {
        assertEquals(0, OntologyChatConversation.class.getConstructors().length);
        assertTrue(Arrays.stream(OntologyChatConversation.class.getDeclaredConstructors()).allMatch(c -> Modifier.isPrivate(c.getModifiers())));
        try (var server = new LocalModelServer()) {
            var client = new OpenAiModelClient(connection(server));
            var registry = emptyRegistry();
            var conversation = OntologyChatConversation.create(client, registry, () -> true);
            try {
                assertFalse(client.isClosed()); assertTrue(server.requests.isEmpty());
                assertEquals(server.text, conversation.reply("one actual prompt"));
                assertEquals(1, server.requests.size());
                clearInvocations(registry);
                conversation.close(); conversation.close();
                assertTrue(client.isClosed());
                verifyNoInteractions(registry);
                assertThrows(CancellationException.class, () -> conversation.reply("closed"));
                assertEquals(1, server.requests.size());
            } finally { conversation.close(); client.close(); }
        }
    }

    @Test public void factoryClosesItsOwnedClientOnRuntimeOrLinkagePreparationFailure() throws Exception {
        try (var server = new LocalModelServer()) {
            for (Throwable failure : List.of(new IllegalStateException("synthetic preparation failure"), new NoClassDefFoundError("synthetic missing dependency"))) {
                var registry = mock(ToolRegistry.class);
                when(registry.listTools()).thenThrow(failure);
                var client = new OpenAiModelClient(connection(server));
                try {
                    var thrown = assertThrows(failure.getClass(), () -> OntologyChatConversation.create(client, registry, () -> true));
                    assertSame(failure, thrown); assertTrue(client.isClosed()); assertTrue(server.requests.isEmpty());
                } finally { client.close(); }
            }
        }
    }

    @Test public void factoryRejectsInvalidPreparedStateAndRequiredInputsWithoutLeakingResources() throws Exception {
        try (var server = new LocalModelServer()) {
            var registry = emptyRegistry(); var config = connection(server);
            assertThrows(NullPointerException.class, () -> OntologyChatConversation.create((ModelConnection) null, registry, () -> true));
            assertThrows(NullPointerException.class, () -> OntologyChatConversation.create(config, registry, null));
            var missingRegistry = new OpenAiModelClient(config);
            try { assertThrows(NullPointerException.class, () -> OntologyChatConversation.create(missingRegistry, null, () -> true)); assertTrue(missingRegistry.isClosed()); }
            finally { missingRegistry.close(); }
            var missingGuard = new OpenAiModelClient(config);
            try { assertThrows(NullPointerException.class, () -> OntologyChatConversation.create(missingGuard, registry, null)); assertTrue(missingGuard.isClosed()); }
            finally { missingGuard.close(); }
            var closed = new OpenAiModelClient(config); closed.close();
            assertThrows(IllegalStateException.class, () -> OntologyChatConversation.create(closed, registry, () -> true));
            assertTrue(server.requests.isEmpty());
        }
    }

    @Test public void separatePublicFactoryCallsRetainIndependentGuardsMemoryAndLifetimes() throws Exception {
        try (var server = new LocalModelServer()) {
            var current = new AtomicBoolean(true); var registry = emptyRegistry(); var config = connection(server);
            try (var first = OntologyChatConversation.create(config, registry, current::get);
                 var second = OntologyChatConversation.create(config, registry, () -> true)) {
                assertTrue(server.requests.isEmpty());
                first.reply("private first conversation");
                current.set(false);
                assertThrows(CancellationException.class, () -> first.reply("stale"));
                first.close();
                second.reply("independent second conversation");
                assertEquals(2, server.requests.size());
                assertFalse(server.requests.getLast().json().path("messages").toString().contains("private first conversation"));
                second.reply("follow-up second conversation");
                assertEquals(3, server.requests.size());
            }
        }
    }
}
