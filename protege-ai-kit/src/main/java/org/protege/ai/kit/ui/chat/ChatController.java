package org.protege.ai.kit.ui.chat;

import org.protege.ai.kit.chat.agent.ChatConversation;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

public final class ChatController implements AutoCloseable {

    public enum Kind { USER, ASSISTANT, RESET, ERROR }

    public record Update(Kind kind, String text, boolean busy) {}

    private final Function<BooleanSupplier, ChatConversation> conversationFactory;
    private final Consumer<Update> updateListener;
    private final Executor executor;
    private final Duration timeout;
    private final ExecutorService worker;
    private final ScheduledExecutorService timer;

    private volatile long conversationVersion;
    private volatile boolean closed;
    private boolean busy;
    private ChatConversation conversation;
    private Future<?> active;
    private ScheduledFuture<?> alarm;

    public ChatController(Function<BooleanSupplier, ChatConversation> conversationFactory,
                          Consumer<Update> updateListener,
                          Executor executor, Duration timeout) {
        this.conversationFactory = Objects.requireNonNull(conversationFactory);
        this.updateListener = Objects.requireNonNull(updateListener);
        this.executor = Objects.requireNonNull(executor);
        this.timeout = Objects.requireNonNull(timeout);
        if (timeout.isNegative() || timeout.isZero()) throw new IllegalArgumentException("Timeout must be positive");
        this.worker = Executors.newSingleThreadExecutor(task -> daemon(task, "protege-ontology-chat"));
        this.timer = Executors.newSingleThreadScheduledExecutor(task -> daemon(task, "protege-ontology-chat-timeout"));
    }

    private static Thread daemon(Runnable task, String name) {
        var thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    public synchronized boolean send(String message) {
        if (closed || busy || message == null || message.isBlank()) return false;
        long requestVersion = conversationVersion;  // conversation version captured when this request started.
        busy = true;
        deliver(requestVersion, new Update(Kind.USER, message, true));
        var task = new FutureTask<Void>(() -> { reply(requestVersion, message); return null; });
        active = task;
        alarm = timer.schedule(() -> executor.execute(() -> timedOut(requestVersion)), timeout.toMillis(), TimeUnit.MILLISECONDS);
        worker.execute(task);
        return true;
    }

    private void reply(long requestVersion, String message) {
        ChatConversation activeConversation;
        synchronized (this) {
            if (!current(requestVersion)) return;
            activeConversation = conversation;
        }
        try {
            if (activeConversation == null) {
                activeConversation = conversationFactory.apply(() -> current(requestVersion));
                synchronized (this) {
                    if (!current(requestVersion)) { activeConversation.close(); return; }
                    conversation = activeConversation;
                }
            }
            String response = activeConversation.reply(message);
            if (response == null || response.isBlank()) throw new IllegalStateException("The model returned no text.");
            complete(requestVersion, new Update(Kind.ASSISTANT, response, false));
        } catch (CancellationException e) {
            complete(requestVersion, new Update(Kind.ERROR, "Request cancelled.", false));
        } catch (Exception | LinkageError e) {
            // Transport errors can contain endpoint/authentication details. Never echo them to the transcript.
            complete(requestVersion, new Update(Kind.ERROR, "Request failed. Check the connection settings and try again.", false));
        }
    }

    private void complete(long requestVersion, Update update) {
        executor.execute(() -> {
            synchronized (this) {
                if (!current(requestVersion)) return;
                busy = false;
                active = null;
                if (alarm != null) alarm.cancel(false);
                alarm = null;
            }
            updateListener.accept(update);
        });
    }

    private boolean current(long requestVersion) {
        return !closed && conversationVersion == requestVersion;
    }

    private void deliver(long requestVersion, Update update) {
        executor.execute(() -> { if (current(requestVersion)) updateListener.accept(update); });
    }

    public synchronized void reset(String reason) {
        if (closed) return;
        invalidate();
        deliver(conversationVersion, new Update(Kind.RESET, reason, false));
    }

    private synchronized void timedOut(long requestVersion) {
        if (!current(requestVersion) || !busy) return;
        invalidate();
        deliver(conversationVersion, new Update(Kind.ERROR, "Request timed out. The conversation was cleared.", false));
    }

    private void invalidate() {
        conversationVersion++;
        busy = false;
        if (active != null) active.cancel(true);
        if (alarm != null) alarm.cancel(false);
        active = null;
        alarm = null;
        if (conversation != null) conversation.close();
        conversation = null;
    }

    public synchronized boolean isBusy() { return busy; }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        invalidate();
        worker.shutdownNow();
        timer.shutdownNow();
    }
}
