package jc121f1.services.instance;

import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.DockerContainer;
import jc121f1.model.instance.dao.Instance;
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
            await(store.list()).forEach(row -> ids.add(row.id()));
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
                    Instance row = await(store.get(id, true)).orElse(null);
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
        ComputeStatus status = container == null ? ComputeStatus.MISSING : container.getStatus();
        if (row == null) {
            docker.refreshMapping(id, null);
            if (container != null) {
                report(new InstanceRepairEvent(id, null, status, null, Action.QUARANTINE));
            }
            return;
        }
        docker.refreshMapping(id, container);
        InstanceState intent = row.state();
        InstanceState result;
        Action action = Action.COMPLETE;
        switch (intent) {
            case RUNNING, STARTING -> {
                if (intent == RUNNING) {
                    if (status == ComputeStatus.RUNNING) {
                        return;
                    }
                    row = transition(row, STARTING);
                }
                if (status == ComputeStatus.MISSING) {
                    await(docker.create(row));
                    action = Action.RECREATE;
                } else if (status == ComputeStatus.STOPPED) {
                    action = Action.START;
                }
                if (status != ComputeStatus.RUNNING) {
                    await(docker.start(row));
                }
                result = RUNNING;
            }
            case STOPPED, STOPPING -> {
                if (intent == STOPPED) {
                    if (status == ComputeStatus.STOPPED) {
                        return;
                    }
                    row = transition(row, STOPPING);
                }
                if (status == ComputeStatus.RUNNING) {
                    await(docker.stop(row));
                    action = Action.STOP;
                }
                result = status == ComputeStatus.MISSING ? MISSING : STOPPED;
            }
            case DELETING -> {
                await(docker.delete(row));
                await(store.delete(row));
                report(new InstanceRepairEvent(id, intent, status, null, Action.DELETE));
                return;
            }
            default -> {
                return;
            } // MISSING may reflect health, not a request to restart.
        }
        transition(row, result);
        report(new InstanceRepairEvent(id, intent, status, result, action));
    }

    private Instance transition(Instance row, InstanceState state) {
        return await(store.update(row, row.toBuilder().state(state).build()));
    }

    private void report(InstanceRepairEvent event) {
        log.info("Instance repair {}", event);
        events.publish(event);
    }

    private <T> T await(CompletableFuture<T> future) {
        try {
            T result = future.get();
            if (closed) {
                throw new IllegalStateException("Reconciler closed");
            }
            return result;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CompletionException(interrupted);
        } catch (ExecutionException error) {
            throw new CompletionException(error.getCause());
        }
    }
}
