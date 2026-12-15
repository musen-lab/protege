package org.protege.ai.kit.ui.chat;

import org.protege.ai.kit.chat.agent.ChatConversation;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** Serial background conversation work with generation-scoped UI delivery. Owns its worker/timer only. */
public final class ChatController implements AutoCloseable {
    public enum Kind { USER, ASSISTANT, RESET, ERROR }
    public record Update(Kind kind, String text, boolean busy) {}

    private final Function<BooleanSupplier, ChatConversation> factory;
    private final Consumer<Update> listener;
    private final Executor ui;
    private final Duration timeout;
    private final ExecutorService worker;
    private final ScheduledExecutorService timer;
    private volatile long generation;
    private volatile boolean closed;
    private boolean busy;
    private ChatConversation conversation;
    private Future<?> active;
    private ScheduledFuture<?> alarm;

    public ChatController(Function<BooleanSupplier, ChatConversation> factory,
                          Consumer<Update> listener,
                          Executor ui, Duration timeout) {
        this.factory = Objects.requireNonNull(factory);
        this.listener = Objects.requireNonNull(listener);
        this.ui = Objects.requireNonNull(ui);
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
        long token = generation;
        busy = true;
        deliver(token, new Update(Kind.USER, message, true));
        var task = new FutureTask<Void>(() -> { reply(token, message); return null; });
        active = task;
        alarm = timer.schedule(() -> ui.execute(() -> timedOut(token)), timeout.toMillis(), TimeUnit.MILLISECONDS);
        worker.execute(task);
        return true;
    }

    private void reply(long token, String message) {
        ChatConversation session;
        synchronized (this) {
            if (!current(token)) return;
            session = conversation;
        }
        try {
            if (session == null) {
                session = factory.apply(() -> current(token));
                synchronized (this) {
                    if (!current(token)) { session.close(); return; }
                    conversation = session;
                }
            }
            String response = session.reply(message);
            if (response == null || response.isBlank()) throw new IllegalStateException("The model returned no text.");
            complete(token, new Update(Kind.ASSISTANT, response, false));
        } catch (CancellationException e) {
            complete(token, new Update(Kind.ERROR, "Request cancelled.", false));
        } catch (Exception | LinkageError e) {
            // Transport errors can contain endpoint/authentication details. Never echo them to the transcript.
            complete(token, new Update(Kind.ERROR, "Request failed. Check the connection settings and try again.", false));
        }
    }

    private void complete(long token, Update update) {
        ui.execute(() -> {
            synchronized (this) {
                if (!current(token)) return;
                busy = false;
                active = null;
                if (alarm != null) alarm.cancel(false);
                alarm = null;
            }
            listener.accept(update);
        });
    }

    private boolean current(long token) {
        return !closed && generation == token;
    }

    private void deliver(long token, Update update) {
        ui.execute(() -> { if (current(token)) listener.accept(update); });
    }

    public synchronized void reset(String reason) {
        if (closed) return;
        invalidate();
        deliver(generation, new Update(Kind.RESET, reason, false));
    }

    private synchronized void timedOut(long token) {
        if (!current(token) || !busy) return;
        invalidate();
        deliver(generation, new Update(Kind.ERROR, "Request timed out. The conversation was cleared.", false));
    }

    private void invalidate() {
        generation++;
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
