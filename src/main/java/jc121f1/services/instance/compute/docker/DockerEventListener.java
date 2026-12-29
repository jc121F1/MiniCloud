package jc121f1.services.instance.compute.docker;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.model.Event;
import com.github.dockerjava.api.model.EventActor;
import com.google.common.base.Preconditions;
import jc121f1.services.instance.events.EventBus;

import javax.inject.Inject;
import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class DockerEventListener implements AutoCloseable {

    private final Map<EventKey, CompletableFuture<Event>> pendingEvents =
            new ConcurrentHashMap<>();

    private final DockerClient dockerClient;
    private final EventBus eventBus;
    private volatile ResultCallback.Adapter<Event> callback;
    private final AtomicReference<Throwable> terminalFailure = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Duration eventTimeout;
    private final ScheduledExecutorService reconnectExecutor;
    private final long initialReconnectDelayMillis;
    private final long maximumReconnectDelayMillis;
    private final AtomicReference<Thread> reconnectThread = new AtomicReference<>();
    private final AtomicBoolean reconnectScheduled = new AtomicBoolean();
    private volatile long reconnectDelayMillis;
    private volatile long generation;
    private final Object initializationLock = new Object();
    private volatile boolean initialized;

    @Inject
    public DockerEventListener(DockerClient dockerClient, EventBus eventBus) {
        this(dockerClient, eventBus, Duration.ofSeconds(60), Duration.ofMillis(100), Duration.ofSeconds(5));
    }

    DockerEventListener(DockerClient dockerClient, EventBus eventBus, Duration eventTimeout) throws IllegalArgumentException {
        this(dockerClient, eventBus, eventTimeout, Duration.ofMillis(100), Duration.ofSeconds(5));
    }

    DockerEventListener(DockerClient dockerClient, EventBus eventBus, Duration eventTimeout,
                        Duration initialReconnectDelay, Duration maximumReconnectDelay) {
        if (Objects.requireNonNull(eventTimeout, "eventTimeout").toMillis() <= 0) {
            throw new IllegalArgumentException("Event timeout must be at least one millisecond");
        }
        if (initialReconnectDelay.isNegative() || initialReconnectDelay.isZero()
                || maximumReconnectDelay.compareTo(initialReconnectDelay) < 0) {
            throw new IllegalArgumentException("Invalid Docker event reconnect delays");
        }
        this.dockerClient = dockerClient;
        this.eventBus = eventBus;
        this.eventTimeout = eventTimeout;
        this.initialReconnectDelayMillis = initialReconnectDelay.toMillis();
        this.maximumReconnectDelayMillis = maximumReconnectDelay.toMillis();
        this.reconnectDelayMillis = initialReconnectDelayMillis;
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, "docker-event-reconnect");
            thread.setDaemon(true);
            reconnectThread.set(thread);
            return thread;
        };
        reconnectExecutor = Executors.newSingleThreadScheduledExecutor(factory);
    }

    public void initialize() {
        synchronized (initializationLock) {
            if (closed.get()) {
                throw new IllegalStateException("Docker event listener is closed");
            }
            if (initialized) {
                return;
            }
            try {
                connect();
                if (closed.get()) {
                    throw new IllegalStateException("Docker event listener is closed");
                }
                initialized = true;
            } catch (RuntimeException | Error failure) {
                reconnectExecutor.shutdownNow();
                throw failure;
            }
        }
    }

    private void connect() {
        ResultCallback.Adapter<Event> newCallback;
        synchronized (this) {
            if (closed.get()) {
                return;
            }
            newCallback = callbackFor(++generation);
            callback = newCallback;
            terminalFailure.set(null);
        }
        // SDK subscription may block. Keep wait registration and shutdown independent of it.
        try {
            dockerClient.eventsCmd().exec(newCallback);
        } catch (RuntimeException | Error failure) {
            try {
                newCallback.close();
            } catch (Exception cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private ResultCallback.Adapter<Event> callbackFor(long thisGeneration) {
        return new ResultCallback.Adapter<>() {
            @Override
            public void onStart(Closeable stream) {
                super.onStart(stream);
                if (closed.get() || thisGeneration != generation) {
                    try {
                        super.close();
                    } catch (IOException failure) {
                        throw new UncheckedIOException(failure);
                    }
                }
            }

            @Override
            public void onNext(Event event) {
                if (closed.get() || thisGeneration != generation || terminalFailure.get() != null) {
                    return;
                }
                reconnectDelayMillis = initialReconnectDelayMillis;
                Optional<EventAction> action =
                        EventAction.fromValue(event.getAction());

                if (action.isEmpty()) {
                    return;
                }

                EventActor actor = Preconditions.checkNotNull(event.getActor(),
                        "Docker event actor must not be null");
                EventKey key = new EventKey(actor.getId(), action.get());

                // A subscriber can cancel the wait and register a retry during publication.
                CompletableFuture<Event> future = pendingEvents.get(key);
                if (closed.get() || thisGeneration != generation || terminalFailure.get() != null) {
                    return;
                }
                eventBus.publish(new DockerContainerEvent(
                        actor.getId(),
                        action.get()
                ));

                if (future != null && pendingEvents.remove(key, future)) {
                    future.complete(event);
                }
            }

            @Override
            public void onError(Throwable throwable) {
                streamFailed(thisGeneration, throwable);
            }

            @Override
            public void onComplete() {
                streamFailed(thisGeneration, new IllegalStateException("Docker event stream ended"));
            }
        };

    }

    private void streamFailed(long failedGeneration, Throwable failure) {
        Map<EventKey, CompletableFuture<Event>> failedWaits;
        synchronized (this) {
            if (closed.get() || failedGeneration != generation || !terminalFailure.compareAndSet(null, failure)) {
                return;
            }
            failedWaits = Map.copyOf(pendingEvents);
            pendingEvents.clear();
        }
        // Completion can synchronously inspect Docker. Allow reconnect even if inspection blocks.
        if (reconnectScheduled.compareAndSet(false, true)) {
            long delay = reconnectDelayMillis;
            reconnectDelayMillis = Math.min(maximumReconnectDelayMillis, Math.max(delay + 1, delay * 2));
            try {
                reconnectExecutor.schedule(() -> {
                    reconnectScheduled.set(false);
                    if (!closed.get()) {
                        try {
                            connect();
                        } catch (RuntimeException | Error failureToReconnect) {
                            streamFailed(generation, failureToReconnect);
                        }
                    }
                }, delay, TimeUnit.MILLISECONDS);
            } catch (RejectedExecutionException ignored) {
                reconnectScheduled.set(false);
            }
        }
        failedWaits.values().forEach(future -> future.completeExceptionally(failure));
    }

    public synchronized CompletableFuture<Event> waitFor(
            String containerId,
            EventAction action
    ) {
        if (!initialized && !closed.get()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Docker event listener is not initialized"));
        }
        EventKey key = new EventKey(containerId, action);

        CompletableFuture<Event> future = new CompletableFuture<>();
        Throwable failure = terminalFailure.get();
        if (failure != null) {
            return CompletableFuture.failedFuture(failure);
        }

        CompletableFuture<Event> existing = pendingEvents.putIfAbsent(key, future);

        if (existing != null) {
            future.completeExceptionally(
                    new IllegalStateException(
                            "Already waiting for " + key
                    )
            );
            return future;
        }

        // Remove waits completed by command failures or cancellation, not only Docker events.
        future.whenComplete((event, error) -> pendingEvents.remove(key, future));
        failure = terminalFailure.get();
        if (failure != null) {
            future.completeExceptionally(failure);
        }
        applyDeadline(future);

        return future;
    }

    void applyDeadline(CompletableFuture<Event> future) {
        // CompletableFuture cancels its scheduled timeout when the wait finishes early.
        future.orTimeout(eventTimeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() throws IOException {
        synchronized (this) {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            terminate(new CancellationException("Docker event listener is closed"));
        }
        reconnectExecutor.shutdownNow();
        Thread thread = reconnectThread.get();
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(TimeUnit.SECONDS.toMillis(1));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (callback != null) {
            callback.close();
        }
    }

    private void terminate(Throwable failure) {
        if (terminalFailure.compareAndSet(null, failure)) {
            pendingEvents.forEach((key, future) -> future.completeExceptionally(failure));
        }
    }

    private record EventKey(
            String containerId,
            EventAction action
    ) {
    }
}
