package jc121f1.services.instance;

import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.ReadinessReason;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.store.InstanceStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** One deadline per authorized response, with a shared cap even when Docker outlives the deadline. */
final class ReadinessReader implements AutoCloseable {
    private static final int MAX_INSPECTIONS = 8;
    private final Semaphore permits = new Semaphore(MAX_INSPECTIONS);
    private final Set<Batch> active = ConcurrentHashMap.newKeySet();
    private final ComputeBackend backend;
    private final InstanceStore store;
    private volatile boolean closed;

    ReadinessReader(ComputeBackend backend, InstanceStore store) {
        this.backend = backend;
        this.store = store;
    }

    void invalidate(String id) {
        active.forEach(batch -> batch.invalidated.add(id));
    }

    @Override
    public void close() {
        closed = true;
    }

    List<Instance> read(List<Instance> authorized) {
        if (!(backend instanceof DockerComputeBackend docker) || authorized.isEmpty()) {
            return authorized;
        }
        Batch batch = new Batch();
        active.add(batch);
        try {
            List<CompletableFuture<Void>> workers = new ArrayList<>();
            for (int i = 0; i < Math.min(MAX_INSPECTIONS, authorized.size()) && permits.tryAcquire(); i++) {
                workers.add(CompletableFuture.runAsync(() -> {
                    try {
                        while (!closed && batch.open) {
                            int index = batch.next.getAndIncrement();
                            if (index >= authorized.size()) {
                                break;
                            }
                            Instance instance = authorized.get(index);
                            if (instance.state() == InstanceState.RUNNING) {
                                batch.guards.put(instance.id(), docker.readinessGuard(instance.id()));
                            }
                            ReadinessReason reason = observe(docker, instance);
                            if (batch.open) {
                                batch.results.put(instance.id(), reason);
                            }
                        }
                    } finally {
                        permits.release();
                    }
                }, Thread::startVirtualThread));
            }
            try {
                CompletableFuture.allOf(workers.toArray(CompletableFuture[]::new)).get(1, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (TimeoutException | ExecutionException unavailable) {
                // Unfinished observations are unknown. Workers retain permits until their actual return.
            }
            batch.open = false;
            return authorized.stream().map(row -> {
                ReadinessReason reason = closed || batch.invalidated.contains(row.id())
                        ? ReadinessReason.OBSERVATION_UNAVAILABLE
                        : batch.results.getOrDefault(row.id(), ReadinessReason.OBSERVATION_UNAVAILABLE);
                if (reason == ReadinessReason.HEALTHY && !batch.guards.get(row.id()).getAsBoolean()) {
                    reason = ReadinessReason.OBSERVATION_UNAVAILABLE;
                }
                return row.toBuilder().readiness(reason.readiness()).readinessReason(reason.name()).build();
            }).toList();
        } finally {
            batch.open = false;
            active.remove(batch);
        }
    }

    private ReadinessReason observe(DockerComputeBackend docker, Instance instance) {
        try {
            return switch (instance.state()) {
                case STARTING -> ReadinessReason.STARTING;
                case STOPPING -> ReadinessReason.STOPPING;
                case DELETING -> ReadinessReason.DELETING;
                case MISSING -> ReadinessReason.FAILED;
                case STOPPED -> Boolean.TRUE.equals(instance.stopRequested())
                        ? ReadinessReason.STOPPED : docker.inspectReadiness(instance);
                case RUNNING -> {
                    ReadinessReason reason = docker.inspectReadiness(instance);
                    if (reason == ReadinessReason.HEALTHY && !stillRunning(instance)) {
                        yield ReadinessReason.OBSERVATION_UNAVAILABLE;
                    }
                    yield reason;
                }
            };
        } catch (RuntimeException unavailable) {
            return ReadinessReason.OBSERVATION_UNAVAILABLE;
        }
    }

    private boolean stillRunning(Instance previous) {
        return store.get(previous.id(), true).join().filter(current ->
                current.state() == InstanceState.RUNNING && Objects.equals(current.revision(), previous.revision())
                        && Objects.equals(current.accountId(), previous.accountId())).isPresent();
    }

    private static final class Batch {
        private final Set<String> invalidated = ConcurrentHashMap.newKeySet();
        private final Map<String, ReadinessReason> results = new ConcurrentHashMap<>();
        private final Map<String, BooleanSupplier> guards = new ConcurrentHashMap<>();
        private final AtomicInteger next = new AtomicInteger();
        private volatile boolean open = true;
    }
}
