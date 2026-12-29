package jc121f1.service.instance.compute.docker;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.EventsCmd;
import com.github.dockerjava.api.command.HealthState;
import com.github.dockerjava.api.command.InspectContainerCmd;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.ListContainersCmd;
import com.github.dockerjava.api.command.StopContainerCmd;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.Event;
import com.github.dockerjava.api.model.EventActor;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.compute.docker.DockerContainerEvent;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.compute.docker.DockerEventListener;
import jc121f1.services.instance.compute.docker.EventAction;
import jc121f1.services.instance.compute.ComputeOutcomeException;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.events.InstanceHealthEvent;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

class DockerBackendEventLifecycleTest {
    private final DockerClient client = Mockito.mock(DockerClient.class);
    private final EventBus events = Mockito.mock(EventBus.class);
    private final Instance instance = Mockito.mock(Instance.class);
    private final AtomicReference<Boolean> containerRunning = new AtomicReference<>(true);
    private DockerEventListener listener;
    private ResultCallback.Adapter<Event> callback;

    @Test
    void failedStopReleasesTheWaitSoARetryCanSucceed() throws Exception {
        try (DockerComputeBackend backend = backend(Runnable::run)) {
            StopContainerCmd command = Mockito.mock(StopContainerCmd.class);
            Mockito.when(client.stopContainerCmd("container-1")).thenReturn(command);
            Mockito.doThrow(new IllegalStateException("stop failed")).doNothing().when(command).exec();

            Assertions.assertThatThrownBy(() -> backend.stop(instance).join())
                    .hasRootCauseMessage("stop failed");
            CompletableFuture<Void> retry = backend.stop(instance);
            Assertions.assertThat(retry).isNotDone();
            containerRunning.set(false);
            callback.onNext(stoppedEvent());
            Assertions.assertThat(retry).isCompleted();
            Mockito.verify(command, Mockito.times(2)).exec();
        }
    }

    @Test
    void streamLossDuringStopWaitsForCommandAndInspectsItsLateResult() throws Exception {
        try (DockerComputeBackend backend = backend(Runnable::run)) {
            StopContainerCmd command = Mockito.mock(StopContainerCmd.class);
            Mockito.when(client.stopContainerCmd("container-1")).thenReturn(command);
            Mockito.doAnswer(call -> {
                callback.onError(new IllegalStateException("stream disconnected"));
                Mockito.verify(client, Mockito.never()).inspectContainerCmd(Mockito.anyString());
                containerRunning.set(false);
                return null;
            }).when(command).exec();

            backend.stop(instance).join();

            Mockito.verify(client).inspectContainerCmd("container-1");
            Assertions.assertThat(backend.describeStatuses(List.of(instance)))
                    .containsEntry("i-1", jc121f1.model.instance.ComputeStatus.STOPPED);
        }
    }

    @Test
    void streamFailureReturnsWhileInspectionIsBlocked() throws Exception {
        CountDownLatch inspecting = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean async = new AtomicBoolean();
        Executor executor = work -> {
            if (async.get()) {
                Thread.startVirtualThread(work);
            } else {
                work.run();
            }
        };
        try (DockerComputeBackend backend = backend(executor)) {
            StopContainerCmd command = Mockito.mock(StopContainerCmd.class);
            Mockito.when(client.stopContainerCmd("container-1")).thenReturn(command);
            InspectContainerCmd inspect = client.inspectContainerCmd("container-1");
            InspectContainerResponse response = inspect.exec();
            Mockito.when(inspect.exec()).thenAnswer(call -> {
                inspecting.countDown();
                release.await();
                return response;
            });
            CompletableFuture<Void> result = backend.stop(instance);
            async.set(true);
            try {
                CompletableFuture.runAsync(callback::onComplete).get(2, TimeUnit.SECONDS);
                Assertions.assertThat(inspecting.await(2, TimeUnit.SECONDS)).isTrue();
                Assertions.assertThat(result).isNotDone();
                containerRunning.set(false);
            } finally {
                release.countDown();
            }
            result.get(2, TimeUnit.SECONDS);
        }
    }

    @Test
    void closingBackendDoesNotInspectOnWaitCancellation() throws Exception {
        CompletableFuture<Void> stop;
        try (DockerComputeBackend backend = backend(Runnable::run)) {
            Mockito.when(client.stopContainerCmd("container-1")).thenReturn(Mockito.mock(StopContainerCmd.class));
            stop = backend.stop(instance);
        }
        Assertions.assertThatThrownBy(stop::join).hasCauseInstanceOf(ComputeOutcomeException.class);
        Mockito.verify(client, Mockito.never()).inspectContainerCmd(Mockito.anyString());
    }

    @Test
    void queuedInspectionCannotRunAfterClose() throws Exception {
        ArrayDeque<Runnable> pending = new ArrayDeque<>();
        AtomicBoolean queue = new AtomicBoolean();
        CompletableFuture<Void> stop;
        try (DockerComputeBackend backend = backend(work -> {
            if (queue.get()) {
                pending.add(work);
            } else {
                work.run();
            }
        })) {
            Mockito.when(client.stopContainerCmd("container-1")).thenReturn(Mockito.mock(StopContainerCmd.class));
            stop = backend.stop(instance);
            queue.set(true);
            callback.onNext(stoppedEvent());
        }
        pending.remove().run();
        Assertions.assertThatThrownBy(stop::join).hasCauseInstanceOf(ComputeOutcomeException.class);
        Mockito.verify(client, Mockito.never()).inspectContainerCmd(Mockito.anyString());
    }

    @Test
    void rejectedInspectionLeavesOutcomeUnresolved() throws Exception {
        AtomicBoolean reject = new AtomicBoolean();
        try (DockerComputeBackend backend = backend(work -> {
            if (reject.get()) {
                throw new RejectedExecutionException("closed");
            }
            work.run();
        })) {
            Mockito.when(client.stopContainerCmd("container-1")).thenReturn(Mockito.mock(StopContainerCmd.class));
            CompletableFuture<Void> stop = backend.stop(instance);
            reject.set(true);
            callback.onNext(stoppedEvent());
            Assertions.assertThatThrownBy(stop::join).hasCauseInstanceOf(ComputeOutcomeException.class)
                    .hasRootCauseInstanceOf(RejectedExecutionException.class);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void delayedHealthEventsCannotOverrideContradictoryDockerHealth() throws Exception {
        try (DockerComputeBackend backend = backend(Runnable::run)) {
            ArgumentCaptor<Consumer<DockerContainerEvent>> captor = ArgumentCaptor.forClass(Consumer.class);
            Mockito.verify(events).subscribe(Mockito.eq(DockerContainerEvent.class), captor.capture());
            captor.getValue().accept(new DockerContainerEvent("container-1", EventAction.UNHEALTHY));
            captor.getValue().accept(new DockerContainerEvent("container-1", EventAction.HEALTHY));
            Mockito.verify(client, Mockito.times(2)).inspectContainerCmd("container-1");
            Mockito.verify(events, Mockito.never()).publish(Mockito.any());
            Assertions.assertThat(backend.describeStatuses(List.of(instance)))
                    .containsEntry("i-1", jc121f1.model.instance.ComputeStatus.RUNNING);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void discoveredContainerCannotPublishHealthUntilItsImageIsChecked() throws Exception {
        try (DockerComputeBackend backend = backend(Runnable::run)) {
            ArgumentCaptor<Consumer<DockerContainerEvent>> captor = ArgumentCaptor.forClass(Consumer.class);
            Mockito.verify(events).subscribe(Mockito.eq(DockerContainerEvent.class), captor.capture());
            captor.getValue().accept(new DockerContainerEvent("container-1", EventAction.HEALTHY));
            Mockito.verify(events, Mockito.never()).publish(Mockito.any());
            backend.describeStatuses(List.of(instance));
            captor.getValue().accept(new DockerContainerEvent("container-1", EventAction.UNHEALTHY));
            Mockito.verify(events).publish(new InstanceHealthEvent("i-1", EventAction.UNHEALTHY));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void supersededHealthInspectionDoesNotPublishAnOlderEvent() throws Exception {
        ArrayDeque<Runnable> pending = new ArrayDeque<>();
        AtomicBoolean queue = new AtomicBoolean();
        try (DockerComputeBackend backend = backend(work -> {
            if (queue.get()) {
                pending.add(work);
            } else {
                work.run();
            }
        })) {
            ArgumentCaptor<Consumer<DockerContainerEvent>> captor = ArgumentCaptor.forClass(Consumer.class);
            Mockito.verify(events).subscribe(Mockito.eq(DockerContainerEvent.class), captor.capture());
            backend.describeStatuses(List.of(instance));
            queue.set(true);
            captor.getValue().accept(new DockerContainerEvent("container-1", EventAction.UNHEALTHY));
            captor.getValue().accept(new DockerContainerEvent("container-1", EventAction.HEALTHY));

            pending.removeLast().run();
            pending.removeFirst().run();

            Mockito.verify(events).publish(new InstanceHealthEvent("i-1", EventAction.HEALTHY));
            Mockito.verify(events, Mockito.never()).publish(new InstanceHealthEvent("i-1", EventAction.UNHEALTHY));
        }
    }

    @Test
    void incompleteInspectionCannotConfirmAStop() throws Exception {
        try (DockerComputeBackend backend = backend(Runnable::run)) {
            StopContainerCmd command = Mockito.mock(StopContainerCmd.class);
            Mockito.when(client.stopContainerCmd("container-1")).thenReturn(command);
            containerRunning.set(null);

            CompletableFuture<Void> result = backend.stop(instance);
            callback.onNext(stoppedEvent());

            Assertions.assertThatThrownBy(result::join).hasRootCauseMessage("Docker inspection omitted the running state");
            Assertions.assertThat(backend.describeStatuses(List.of(instance)))
                    .containsEntry("i-1", jc121f1.model.instance.ComputeStatus.RUNNING);
        }
    }

    @Test
    void executorRejectionReleasesTheRegisteredWait() throws Exception {
        AtomicBoolean rejecting = new AtomicBoolean();
        Executor executor = task -> {
            if (rejecting.get()) {
                throw new RejectedExecutionException("executor stopped");
            }
            task.run();
        };
        try (DockerComputeBackend backend = backend(executor)) {
            rejecting.set(true);
            Assertions.assertThatThrownBy(() -> backend.stop(instance).join())
                    .hasCauseInstanceOf(RejectedExecutionException.class);
            CompletableFuture<Event> retry = listener.waitFor("container-1", EventAction.DIE);
            Assertions.assertThat(retry).isNotDone();
            Mockito.verify(client, Mockito.never()).stopContainerCmd(Mockito.anyString());
            retry.cancel(false);
        }
    }

    @Test
    void commandFailureIsResolvedWhenInspectionShowsTheRequestedState() throws Exception {
        try (DockerComputeBackend backend = backend(Runnable::run)) {
            containerRunning.set(false);
            StopContainerCmd command = Mockito.mock(StopContainerCmd.class);
            Mockito.when(client.stopContainerCmd("container-1")).thenReturn(command);
            Mockito.doThrow(new IllegalStateException("transport timed out")).when(command).exec();

            backend.stop(instance).join();
            Mockito.verify(command).exec();
            Assertions.assertThat(backend.describeStatuses(List.of(instance)))
                    .containsEntry("i-1", jc121f1.model.instance.ComputeStatus.STOPPED);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void lateLifecycleEventRefreshesDockerStateBeforeUpdatingTheCache() throws Exception {
        try (DockerComputeBackend backend = backend(Runnable::run)) {
            ArgumentCaptor<Consumer<DockerContainerEvent>> captor = ArgumentCaptor.forClass(Consumer.class);
            Mockito.verify(events).subscribe(Mockito.eq(DockerContainerEvent.class), captor.capture());

            captor.getValue().accept(new DockerContainerEvent("container-1", EventAction.DIE));
            Assertions.assertThat(backend.describeStatuses(List.of(instance)))
                    .containsEntry("i-1", jc121f1.model.instance.ComputeStatus.RUNNING);
        }
    }

    @SuppressWarnings("unchecked")
    private DockerComputeBackend backend(Executor executor) {
        EventsCmd eventCommand = Mockito.mock(EventsCmd.class);
        Mockito.when(client.eventsCmd()).thenReturn(eventCommand);
        listener = new DockerEventListener(client, events);
        listener.initialize();
        ArgumentCaptor<ResultCallback.Adapter<Event>> captor = ArgumentCaptor.forClass(ResultCallback.Adapter.class);
        Mockito.verify(eventCommand).exec(captor.capture());
        callback = captor.getValue();

        Container container = Mockito.mock(Container.class);
        Mockito.when(container.getId()).thenReturn("container-1");
        Mockito.when(container.getLabels()).thenReturn(Map.of(DockerComputeBackend.INSTANCE_LABEL_KEY, "i-1"));
        Mockito.when(container.getNames()).thenReturn(new String[] {"MiniCloud-i-1"});
        Mockito.when(container.getState()).thenReturn("running");
        ListContainersCmd list = Mockito.mock(ListContainersCmd.class);
        Mockito.when(client.listContainersCmd()).thenReturn(list);
        Mockito.when(list.withShowAll(true)).thenReturn(list);
        Mockito.when(list.exec()).thenReturn(List.of(container));
        Mockito.when(instance.id()).thenReturn("i-1");
        InspectContainerCmd inspect = Mockito.mock(InspectContainerCmd.class);
        InspectContainerResponse response = Mockito.mock(InspectContainerResponse.class);
        InspectContainerResponse.ContainerState state = Mockito.mock(InspectContainerResponse.ContainerState.class);
        Mockito.when(client.inspectContainerCmd(Mockito.anyString())).thenReturn(inspect);
        Mockito.when(inspect.exec()).thenReturn(response);
        Mockito.when(response.getState()).thenReturn(state);
        Mockito.when(state.getRunning()).thenAnswer(ignored -> containerRunning.get());
        HealthState health = Mockito.mock(HealthState.class);
        Mockito.when(health.getStatus()).thenReturn("healthy", "unhealthy");
        Mockito.when(state.getHealth()).thenReturn(health);
        DockerComputeBackend backend = new DockerComputeBackend(client, listener, events, executor);
        backend.initialize();
        return backend;
    }

    private Event stoppedEvent() {
        Event event = Mockito.mock(Event.class);
        EventActor actor = Mockito.mock(EventActor.class);
        Mockito.when(event.getAction()).thenReturn("die");
        Mockito.when(event.getActor()).thenReturn(actor);
        Mockito.when(actor.getId()).thenReturn("container-1");
        return event;
    }
}
