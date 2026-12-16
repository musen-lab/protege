package org.protege.ai.kit.ui.chat;

import org.junit.Test;
import org.protege.ai.kit.chat.agent.ChatConversation;

import javax.swing.SwingUtilities;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class ChatControllerTest {
    private static void edt(Runnable action) throws Exception { SwingUtilities.invokeAndWait(action); }
    private static void await(CountDownLatch latch) throws Exception { assertTrue(latch.await(5, TimeUnit.SECONDS)); }
    private static ChatConversation responding(java.util.function.Function<String, String> action) {
        return new ChatConversation() {
            public String reply(String message) { return action.apply(message); }
            public void close() {}
        };
    }

    @Test public void runsConversationOffEdtAndUiCallbacksOnEdtAndRejectsOverlappingSends() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var replied = new CountDownLatch(1);
        var controller = new ChatController(guard -> responding(message -> {
            assertFalse(SwingUtilities.isEventDispatchThread());
            entered.countDown();
            try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return "answer";
        }), update -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            if (update.kind() == ChatController.Kind.ASSISTANT) replied.countDown();
        }, SwingUtilities::invokeLater, Duration.ofSeconds(3));
        try {
            edt(() -> assertTrue(controller.send("first")));
            await(entered);
            edt(() -> { assertTrue(controller.isBusy()); assertFalse(controller.send("overlap")); });
            release.countDown(); await(replied);
            edt(() -> assertFalse(controller.isBusy()));
        } finally { edt(controller::close); release.countDown(); }
    }

    @Test public void resetInvalidatesLateCallbacksAndSerializesNewConversationBehindOldWork() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var nextReply = new CountDownLatch(1);
        var sequence = new AtomicInteger();
        var active = new AtomicInteger();
        var maximum = new AtomicInteger();
        var updates = new CopyOnWriteArrayList<ChatController.Update>();
        var controller = new ChatController(guard -> {
            int conversation = sequence.incrementAndGet();
            return responding(message -> {
                maximum.accumulateAndGet(active.incrementAndGet(), Math::max);
                try {
                    if (conversation == 1) {
                        entered.countDown();
                        boolean done = false;
                        while (!done) {
                            try { release.await(); done = true; }
                            catch (InterruptedException ignored) { /* Simulate a provider that cannot stop immediately. */ }
                        }
                    }
                    return conversation == 1 ? "stale" : "fresh";
                } finally { active.decrementAndGet(); }
            });
        }, update -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            updates.add(update);
            if (update.kind() == ChatController.Kind.ASSISTANT && update.text().equals("fresh")) nextReply.countDown();
        }, SwingUtilities::invokeLater, Duration.ofSeconds(3));
        try {
            edt(() -> controller.send("old")); await(entered);
            edt(() -> { controller.reset("Ontology changed"); assertTrue(controller.send("new")); });
            release.countDown(); await(nextReply);
            assertEquals(2, sequence.get());
            assertEquals(1, maximum.get());
            assertFalse(updates.stream().anyMatch(update -> update.text().equals("stale")));
        } finally { edt(controller::close); release.countDown(); }
    }

    @Test public void disposalCancelsWorkAndSuppressesAllLateUiDelivery() throws Exception {
        var entered = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var updates = new CopyOnWriteArrayList<ChatController.Update>();
        var controller = new ChatController(guard -> responding(message -> {
            entered.countDown();
            try { new CountDownLatch(1).await(); }
            catch (InterruptedException e) { interrupted.countDown(); Thread.currentThread().interrupt(); }
            finally { finished.countDown(); }
            return "late";
        }), updates::add, SwingUtilities::invokeLater, Duration.ofSeconds(3));
        edt(() -> controller.send("first")); await(entered);
        var count = new AtomicInteger();
        edt(() -> { count.set(updates.size()); controller.close(); assertFalse(controller.send("closed")); });
        await(interrupted); await(finished); edt(() -> {});
        assertEquals(count.get(), updates.size());
    }

    @Test public void modelErrorsProduceSafeNonSecretUiState() throws Exception {
        var failed = new CountDownLatch(1);
        var error = new AtomicReference<ChatController.Update>();
        var controller = new ChatController(guard -> responding(message -> {
            throw new IllegalStateException("Authorization: Bearer private-test-value");
        }), update -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            if (update.kind() == ChatController.Kind.ERROR) { error.set(update); failed.countDown(); }
        }, SwingUtilities::invokeLater, Duration.ofSeconds(3));
        try {
            edt(() -> controller.send("first")); await(failed);
            assertFalse(error.get().busy());
            assertFalse(error.get().text().contains("private-test-value"));
            edt(() -> assertFalse(controller.isBusy()));
        } finally { edt(controller::close); }
    }

    @Test public void emptyRepliesAndClientLinkageErrorsProduceFeedbackInsteadOfSilentBusyState() throws Exception {
        for (int mode = 0; mode < 4; mode++) {
            int outcome = mode;
            var failed = new CountDownLatch(1);
            var controller = new ChatController(guard -> responding(message -> {
                if (outcome == 3) throw new NoClassDefFoundError("synthetic-private-client-detail");
                return outcome == 0 ? null : outcome == 1 ? "" : " ";
            }), update -> {
                if (update.kind() == ChatController.Kind.ERROR) {
                    assertFalse(update.busy()); assertFalse(update.text().contains("private-client-detail")); failed.countDown();
                }
            }, SwingUtilities::invokeLater, Duration.ofSeconds(2));
            try {
                edt(() -> assertTrue(controller.send("normal request"))); await(failed);
                edt(() -> assertFalse(controller.isBusy()));
            } finally { edt(controller::close); }
        }
    }

    @Test public void deadlineCancelsTurnAndAllowsFreshSession() throws Exception {
        var timeout = new CountDownLatch(1);
        var replied = new CountDownLatch(1);
        var sequence = new AtomicInteger();
        var controller = new ChatController(guard -> {
            int n = sequence.incrementAndGet();
            return responding(message -> {
                if (n == 1) {
                    try { new CountDownLatch(1).await(); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                return "fresh";
            });
        }, update -> {
            if (update.kind() == ChatController.Kind.ERROR && update.text().contains("timed out")) timeout.countDown();
            if (update.kind() == ChatController.Kind.ASSISTANT) replied.countDown();
        }, SwingUtilities::invokeLater, Duration.ofMillis(150));
        try {
            edt(() -> controller.send("timeout")); await(timeout);
            edt(() -> assertTrue(controller.send("next"))); await(replied);
            assertEquals(2, sequence.get());
        } finally { edt(controller::close); }
    }
}
