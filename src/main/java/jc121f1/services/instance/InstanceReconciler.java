package jc121f1.services.instance;

import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.DockerContainer;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.compute.PortAllocator;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.compute.docker.DockerInventory;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.events.InstanceRepairEvent;
import jc121f1.services.instance.events.InstanceRepairEvent.Action;
import jc121f1.services.instance.store.InstanceStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Supplier;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static jc121f1.model.instance.InstanceState.MISSING;
import static jc121f1.model.instance.InstanceState.RUNNING;
import static jc121f1.model.instance.InstanceState.STARTING;
import static jc121f1.model.instance.InstanceState.STOPPED;
import static jc121f1.model.instance.InstanceState.STOPPING;

@Slf4j
@RequiredArgsConstructor
final class InstanceReconciler implements AutoCloseable {
    private final InstanceStore store;
    private final DockerComputeBackend docker;
    private final EventBus events;
    private final LifecycleActivity activity;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("instance-reconciliation").factory());
    private volatile boolean closed;

    void start(long seconds) {
        if (seconds < 0) {
            throw new IllegalArgumentException("Negative reconciliation interval");
        }
        if (seconds > 0) {
            timer.scheduleWithFixedDelay(this::runOnce, seconds, seconds, TimeUnit.SECONDS);
        }
    }

    @Override
    public void close() {
        closed = true;
        timer.shutdownNow();
    }

    void runOnce() {
        if (closed) {
            return;
        }
        activity.beginPass();
        try {
            Set<String> ids = new LinkedHashSet<>();
            await(store::list).forEach(row -> ids.add(row.id()));
            DockerInventory inventory = docker.inventory();
            ids.addAll(inventory.owned().keySet());
            for (String id : ids) {
                if (closed) {
                    return;
                }
                if (inventory.blocked().contains(id)) {
                    continue;
                }
                try {
                    Instance row = await(() -> store.get(id, true)).orElse(null);
                    if (activity.claim(id)) {
                        try {
                            repair(id, row, inventory.owned().get(id));
                        } finally {
                            activity.release();
                        }
                    }
                } catch (RuntimeException failure) {
                    if (!closed) {
                        log.warn("Deferred instance repair {}", id, failure);
                    }
                }
            }
        } catch (RuntimeException failure) {
            if (!closed) {
                log.warn("Instance inventory unavailable, deferring reconciliation", failure);
            }
        } finally {
            activity.endPass();
        }
    }

    private void repair(String id, Instance row, DockerContainer container) {
        requireOpen();
        ComputeStatus status = container == null ? ComputeStatus.MISSING : container.getStatus();
        if (row == null) {
            docker.refreshMapping(id, null);
            if (container != null) {
                report(new InstanceRepairEvent(id, null, status, null, Action.QUARANTINE));
            }
            return;
        }
        DockerContainer checked = container == null ? null : container.checkedFor(row);
        docker.refreshMapping(id, checked);
        requireOpen();
        if (checked != null && checked.getStatus() == ComputeStatus.IMAGE_MISMATCH) {
            report(new InstanceRepairEvent(id, row.state(), ComputeStatus.IMAGE_MISMATCH, null, Action.QUARANTINE));
            return;
        }
        InstanceState intent = row.state();
        Instance reserved;
        InstanceState result;
        Action action = Action.COMPLETE;
        switch (intent) {
            case RUNNING, STARTING -> {
                if (intent == RUNNING && status == ComputeStatus.RUNNING) {
                    if (row.containerPort() != null) {
                        try {
                            await(() -> docker.verifyPublication(row));
                        } catch (CompletionException failure) {
                            if (!(failure.getCause() instanceof PortAllocator.PublicationMismatch)) {
                                throw failure;
                            }
                            transition(row, MISSING);
                            report(new InstanceRepairEvent(id, intent, status, MISSING, Action.QUARANTINE));
                        }
                    }
                    return;
                }
                reserved = intent == RUNNING ? transition(row, STARTING) : row;
                if (status == ComputeStatus.MISSING) {
                    await(() -> docker.create(reserved));
                    action = Action.RECREATE;
                } else if (status == ComputeStatus.STOPPED) {
                    action = Action.START;
                }
                if (status != ComputeStatus.RUNNING) {
                    try {
                        await(() -> docker.start(reserved));
                    } catch (CompletionException failure) {
                        if (failure.getCause() instanceof PortAllocator.BindConflict) {
                            transition(reserved, STOPPED);
                        }
                        throw failure;
                    }
                } else if (reserved.containerPort() != null) {
                    await(() -> docker.verifyPublication(reserved));
                }
                result = RUNNING;
            }
            case STOPPED, STOPPING -> {
                if (intent == STOPPED && status == ComputeStatus.STOPPED) {
                    return;
                }
                reserved = intent == STOPPED ? transition(row, STOPPING) : row;
                if (status == ComputeStatus.RUNNING) {
                    await(() -> docker.stop(reserved));
                    action = Action.STOP;
                }
                result = status == ComputeStatus.MISSING ? MISSING : STOPPED;
            }
            case DELETING -> {
                await(() -> docker.delete(row));
                await(() -> store.delete(row));
                report(new InstanceRepairEvent(id, intent, status, null, Action.DELETE));
                return;
            }
            case MISSING -> {
                // Older controllers also wrote MISSING on failed health checks. A recovered process
                // needs no Docker command. Only update the same strongly read revision.
                if (status != ComputeStatus.RUNNING || !docker.canRecoverMissing(row)) {
                    return;
                }
                reserved = row;
                result = RUNNING;
            }
            default -> {
                return;
            }
        }
        transition(reserved, result);
        report(new InstanceRepairEvent(id, intent, status, result, action));
    }

    private Instance transition(Instance row, InstanceState state) {
        return await(() -> store.update(row, row.toBuilder().state(state).build()));
    }

    private void report(InstanceRepairEvent event) {
        log.info("Instance repair {}", event);
        events.publish(event);
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Reconciler closed");
        }
    }

    private <T> T await(Supplier<CompletableFuture<T>> operation) {
        try {
            requireOpen();
            T result = operation.get().get();
            requireOpen();
            return result;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CompletionException(interrupted);
        } catch (ExecutionException error) {
            throw new CompletionException(error.getCause());
        }
    }
}
