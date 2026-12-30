package jc121f1.service.instance;

import jc121f1.model.instance.dao.Instance;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.InstanceState;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.PortAllocator;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.compute.docker.EventAction;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.events.InstanceHealthEvent;
import jc121f1.services.instance.store.InstanceStore;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

class InstanceStartupTest {
    private final InstanceStore store = Mockito.mock(InstanceStore.class);
    private final ComputeBackend backend = Mockito.mock(ComputeBackend.class);
    private final EventBus events = Mockito.mock(EventBus.class);
    private final InstanceServiceImpl service = new InstanceServiceImpl(Clock.systemUTC(), backend, events, store,
            Mockito.mock(AuthorizationService.class));

    @Test
    void constructionHasNoIoOrSubscriptionsAndClosingPreventsInitialization() {
        Mockito.verifyNoInteractions(store, backend, events);
        service.close();
        Assertions.assertThatThrownBy(service::initialize).hasMessage("Instance service is closed");
        Mockito.verifyNoInteractions(store, backend, events);
    }

    @Test
    @SuppressWarnings("unchecked")
    void initializationAndCloseAreRepeatSafeAndUnsubscribeTheOriginalConsumer() {
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of()));
        service.initialize();
        service.initialize();
        service.close();
        service.close();
        ArgumentCaptor<Consumer<InstanceHealthEvent>> consumer = ArgumentCaptor.forClass(Consumer.class);
        Mockito.verify(events).subscribe(Mockito.eq(InstanceHealthEvent.class), consumer.capture());
        Mockito.verify(events).unsubscribe(InstanceHealthEvent.class, consumer.getValue());
        Mockito.verify(store).list();
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void initializationWaitsForTheStoreScanBeforeReturning() throws Exception {
        CompletableFuture<List<Instance>> rows = new CompletableFuture<>();
        CountDownLatch scanStarted = new CountDownLatch(1);
        Mockito.when(store.list()).thenAnswer(call -> {
            scanStarted.countDown();
            return rows;
        });
        CompletableFuture<Void> startup = CompletableFuture.runAsync(service::initialize);
        try {
            Assertions.assertThat(scanStarted.await(2, TimeUnit.SECONDS)).isTrue();
            Assertions.assertThat(startup).isNotDone();
            rows.complete(List.of());
            startup.get(2, TimeUnit.SECONDS);
        } finally {
            rows.complete(List.of());
            service.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void healthCannotRestoreMissingInstanceBeforeStartupChecksThePin() throws Exception {
        Instance missing = Instance.builder().id("i-1").state(InstanceState.MISSING)
                .imageDigest("sha256:" + "a".repeat(64)).build();
        CompletableFuture<List<Instance>> scan = new CompletableFuture<>();
        Mockito.when(store.list()).thenReturn(scan);
        Mockito.when(store.get("i-1")).thenReturn(CompletableFuture.completedFuture(java.util.Optional.of(missing)));
        Mockito.when(backend.describeStatuses(List.of(missing)))
                .thenReturn(Map.of("i-1", ComputeStatus.IMAGE_MISMATCH));
        CompletableFuture<Void> startup = CompletableFuture.runAsync(service::initialize);
        try {
            Mockito.verify(store, Mockito.timeout(2000)).list();
            ArgumentCaptor<Consumer<InstanceHealthEvent>> consumer = ArgumentCaptor.forClass(Consumer.class);
            Mockito.verify(events).subscribe(Mockito.eq(InstanceHealthEvent.class), consumer.capture());
            consumer.getValue().accept(new InstanceHealthEvent("i-1", EventAction.HEALTHY));
            scan.complete(List.of(missing));
            startup.get(2, TimeUnit.SECONDS);
            Mockito.verify(backend).describeStatuses(List.of(missing));
            Mockito.verifyNoMoreInteractions(store, backend);
        } finally {
            scan.complete(List.of(missing));
            service.close();
        }
    }

    @Test
    void startupDefersMismatchedImageWithoutAcceptingOrRecreatingIt() {
        Instance starting = Instance.builder().id("i-1").state(InstanceState.STARTING).build();
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of(starting)));
        Mockito.when(backend.describeStatuses(List.of(starting)))
                .thenReturn(Map.of("i-1", ComputeStatus.IMAGE_MISMATCH));
        try (service) {
            service.initialize();
            Mockito.verify(store).list();
            Mockito.verify(backend).describeStatuses(List.of(starting));
            Mockito.verifyNoMoreInteractions(store, backend);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void startupQuarantinesOnlyConfirmedPortDriftAndHealthCannotBypassVerification() {
        DockerComputeBackend docker = Mockito.mock();
        Instance running = Instance.builder().id("i-web").state(InstanceState.RUNNING)
                .containerPort(80).assignedHostPort(50123).build();
        Instance uncertain = running.toBuilder().id("i-unknown").assignedHostPort(50124).build();
        Instance missing = running.toBuilder().state(InstanceState.MISSING).build();
        var rows = List.of(uncertain, running);
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(rows));
        Mockito.when(docker.describeStatuses(rows)).thenReturn(Map.of(
                running.id(), ComputeStatus.RUNNING, uncertain.id(), ComputeStatus.RUNNING));
        Mockito.when(docker.verifyPublication(uncertain)).thenReturn(
                CompletableFuture.failedFuture(new TimeoutException()));
        Mockito.when(docker.verifyPublication(running)).thenReturn(
                CompletableFuture.failedFuture(new PortAllocator.PublicationMismatch()));
        Mockito.when(store.update(running, missing)).thenReturn(CompletableFuture.completedFuture(missing));
        Mockito.when(store.get(running.id())).thenReturn(CompletableFuture.completedFuture(java.util.Optional.of(missing)));
        Mockito.when(docker.verifyPublication(missing)).thenReturn(
                CompletableFuture.failedFuture(new PortAllocator.PublicationMismatch()));
        try (var recovering = new InstanceServiceImpl(Clock.systemUTC(), docker, events, store,
                Mockito.mock(AuthorizationService.class))) {
            recovering.initialize();
            Mockito.verify(store).update(running, missing);
            Mockito.verify(docker).verifyPublication(uncertain);
            ArgumentCaptor<Consumer<InstanceHealthEvent>> handler = ArgumentCaptor.forClass(Consumer.class);
            Mockito.verify(events).subscribe(Mockito.eq(InstanceHealthEvent.class), handler.capture());
            handler.getValue().accept(new InstanceHealthEvent(running.id(), EventAction.HEALTHY));
            Mockito.verify(docker, Mockito.never()).verifyPublication(missing);
            Mockito.verify(store, Mockito.times(1)).update(Mockito.any(), Mockito.any());
            Mockito.verify(docker, Mockito.never()).stop(Mockito.any());
            Mockito.verify(docker, Mockito.never()).delete(Mockito.any());
        }
    }

    @Test
    void recoveryOfConfirmedBindFailureRestoresStoppedAndPreservesAllocation() {
        Instance starting = Instance.builder().id("i-1").name("example").accountId("a-1")
                .containerPort(80).assignedHostPort(51234).state(InstanceState.STARTING).revision(3L).build();
        Instance stopped = starting.toBuilder().state(InstanceState.STOPPED).build();
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of(starting)));
        Mockito.when(backend.describeStatuses(List.of(starting))).thenReturn(Map.of("i-1", ComputeStatus.STOPPED));
        Mockito.when(backend.start(starting)).thenReturn(CompletableFuture.failedFuture(new PortAllocator.BindConflict()));
        Mockito.when(store.update(starting, stopped)).thenReturn(CompletableFuture.completedFuture(stopped));
        try (service) {
            service.initialize();
            Mockito.verify(store).update(starting, stopped);
            Mockito.verify(backend, Mockito.never()).delete(Mockito.any());
            Mockito.verify(backend, Mockito.never()).create(Mockito.any());
        }
    }

    @Test
    void restartRecoveryCompletesAnAlreadyRunningStartWithoutRecreatingItsContainer() {
        Instance starting = Instance.builder().id("i-1").name("example").accountId("a-1")
                .state(InstanceState.STARTING).revision(3L).build();
        Instance running = starting.toBuilder().state(InstanceState.RUNNING).build();
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of(starting)));
        Mockito.when(backend.describeStatuses(List.of(starting))).thenReturn(Map.of("i-1", ComputeStatus.RUNNING));
        Mockito.when(store.update(starting, running)).thenReturn(CompletableFuture.completedFuture(running));

        service.initialize();

        Mockito.verify(store).update(starting, running);
        Mockito.verify(backend, Mockito.never()).create(Mockito.any());
        Mockito.verify(backend, Mockito.never()).start(Mockito.any());
    }

    @Test
    void restartRecoveryDoesNotRecreateAContainerForAnInterruptedStop() {
        Instance stopping = Instance.builder().id("i-2").name("example").accountId("a-1")
                .state(InstanceState.STOPPING).revision(4L).build();
        Instance missing = stopping.toBuilder().state(InstanceState.MISSING).build();
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of(stopping)));
        Mockito.when(backend.describeStatuses(List.of(stopping))).thenReturn(Map.of("i-2", ComputeStatus.MISSING));
        Mockito.when(store.update(stopping, missing)).thenReturn(CompletableFuture.completedFuture(missing));

        service.initialize();

        Mockito.verify(store).update(stopping, missing);
        Mockito.verify(backend, Mockito.never()).create(Mockito.any());
        Mockito.verify(backend, Mockito.never()).stop(Mockito.any());
    }

    @Test
    void startupDeadlinePreservesAnUnresolvedTransitionAndClosesTheService() {
        Instance starting = Instance.builder().id("i-3").name("example").accountId("a-1")
                .state(InstanceState.STARTING).revision(5L).build();
        Instance later = Instance.builder().id("i-4").name("later").accountId("a-1")
                .state(InstanceState.STARTING).revision(6L).build();
        CompletableFuture<Void> start = new CompletableFuture<>();
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of(starting, later)));
        Mockito.when(backend.describeStatuses(List.of(starting, later))).thenReturn(Map.of(
                "i-3", ComputeStatus.STOPPED, "i-4", ComputeStatus.STOPPED));
        Mockito.when(backend.start(starting)).thenReturn(start);
        InstanceServiceImpl boundedService = new InstanceServiceImpl(Clock.systemUTC(), backend, events, store,
                Mockito.mock(AuthorizationService.class), Duration.ofMillis(100));

        Assertions.assertThatThrownBy(boundedService::initialize)
                .hasRootCauseInstanceOf(TimeoutException.class);
        start.complete(null);

        Mockito.verify(store, Mockito.never()).update(Mockito.any(), Mockito.any());
        Mockito.verify(backend, Mockito.never()).create(Mockito.any());
        Mockito.verify(backend, Mockito.never()).start(later);
        Assertions.assertThatThrownBy(() -> boundedService.initialize())
                .hasMessage("Instance service is closed");
    }

    @Test
    void deadlineBoundsStoreScanBlockingBeforeItReturnsAFuture() throws Exception {
        CountDownLatch scanning = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch returned = new CountDownLatch(1);
        Instance pending = Instance.builder().id("i-1").state(InstanceState.STARTING).build();
        Mockito.when(store.list()).thenAnswer(call -> {
            scanning.countDown();
            release.await();
            returned.countDown();
            return CompletableFuture.completedFuture(List.of(pending));
        });
        InstanceServiceImpl bounded = new InstanceServiceImpl(Clock.systemUTC(), backend, events, store,
                Mockito.mock(AuthorizationService.class), Duration.ofMillis(500));
        CompletableFuture<Void> startup = CompletableFuture.runAsync(bounded::initialize);
        try {
            Assertions.assertThat(scanning.await(2, TimeUnit.SECONDS)).isTrue();
            Assertions.assertThatThrownBy(() -> startup.get(3, TimeUnit.SECONDS))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class)
                    .hasRootCauseInstanceOf(TimeoutException.class);
            Mockito.verify(events).unsubscribe(Mockito.eq(InstanceHealthEvent.class), Mockito.any());
        } finally {
            release.countDown();
        }
        Assertions.assertThat(returned.await(2, TimeUnit.SECONDS)).isTrue();
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void recoveredCreateCompletingAfterDeadlineDoesNotStartTheContainer() {
        Instance starting = Instance.builder().id("i-1").state(InstanceState.STARTING).build();
        CompletableFuture<Void> create = new CompletableFuture<>();
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of(starting)));
        Mockito.when(backend.describeStatuses(List.of(starting))).thenReturn(Map.of());
        Mockito.when(backend.create(starting)).thenReturn(create);
        InstanceServiceImpl bounded = new InstanceServiceImpl(Clock.systemUTC(), backend, events, store,
                Mockito.mock(AuthorizationService.class), Duration.ofMillis(250));

        Assertions.assertThatThrownBy(bounded::initialize).hasRootCauseInstanceOf(TimeoutException.class);
        Mockito.verify(backend).create(starting);
        create.complete(null);

        Mockito.verify(backend, Mockito.never()).start(Mockito.any());
        Mockito.verify(store, Mockito.never()).update(Mockito.any(), Mockito.any());
    }

    @Test
    void recoveredDeleteCompletingAfterDeadlineKeepsTheReservation() {
        Instance deleting = Instance.builder().id("i-1").state(InstanceState.DELETING).build();
        CompletableFuture<Void> delete = new CompletableFuture<>();
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of(deleting)));
        Mockito.when(backend.describeStatuses(List.of(deleting))).thenReturn(Map.of());
        Mockito.when(backend.delete(deleting)).thenReturn(delete);
        InstanceServiceImpl bounded = new InstanceServiceImpl(Clock.systemUTC(), backend, events, store,
                Mockito.mock(AuthorizationService.class), Duration.ofMillis(250));

        Assertions.assertThatThrownBy(bounded::initialize).hasRootCauseInstanceOf(TimeoutException.class);
        Mockito.verify(backend).delete(deleting);
        delete.complete(null);

        Mockito.verify(store, Mockito.never()).delete(Mockito.any());
    }

    @Test
    void asynchronousStartupFailurePropagatesAndRemovesSubscription() {
        IllegalStateException failure = new IllegalStateException("database unavailable");
        Mockito.when(store.list()).thenReturn(CompletableFuture.failedFuture(failure));
        Assertions.assertThatThrownBy(service::initialize).isSameAs(failure);
        Mockito.verify(events).unsubscribe(Mockito.eq(InstanceHealthEvent.class), Mockito.any());
        Assertions.assertThatThrownBy(service::initialize).hasMessage("Instance service is closed");
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void synchronousStartupFailurePreservesOriginalErrorWhenCleanupFails() {
        IllegalStateException failure = new IllegalStateException("scan failed");
        IllegalStateException cleanup = new IllegalStateException("unsubscribe failed");
        Mockito.when(store.list()).thenThrow(failure);
        Mockito.doThrow(cleanup).when(events).unsubscribe(Mockito.eq(InstanceHealthEvent.class), Mockito.any());
        Assertions.assertThatThrownBy(service::initialize).isSameAs(failure).hasSuppressedException(cleanup);
    }
}
