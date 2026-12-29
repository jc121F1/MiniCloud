package jc121f1.service.instance;

import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.api.request.CreateInstanceRequest;
import jc121f1.model.instance.api.request.DeleteInstanceRequest;
import jc121f1.model.instance.api.request.StartInstanceRequest;
import jc121f1.model.instance.api.request.StopInstanceRequest;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.ComputeOutcomeException;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.store.InstanceStore;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.ArgumentCaptor;

import java.net.SocketTimeoutException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

class InstanceLifecycleFailureTest {
    private final InstanceStore store = Mockito.mock(InstanceStore.class);
    private final ComputeBackend backend = Mockito.mock(ComputeBackend.class);
    private final AuthenticatedSession caller = new AuthenticatedSession("a-1", "u-1", Session.SubjectType.USER);
    private final Instance stopped = Instance.builder().id("i-1").name("example").accountId("a-1")
            .state(InstanceState.STOPPED).revision(1L).build();
    private InstanceServiceImpl service;

    @BeforeEach
    void setup() {
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of()));
        Mockito.when(store.get("i-1")).thenReturn(CompletableFuture.completedFuture(Optional.of(stopped)));
        service = new InstanceServiceImpl(Clock.systemUTC(), backend, Mockito.mock(EventBus.class), store,
                Mockito.mock(AuthorizationService.class));
        service.initialize();
    }

    @Test
    void losingStartReservationDoesNotReachBackend() {
        Mockito.when(store.update(Mockito.any(), Mockito.any()))
                .thenReturn(CompletableFuture.failedFuture(new ConflictException("stale")));
        Assertions.assertThatThrownBy(() -> service.start(caller, startRequest()))
                .isInstanceOf(ConflictException.class);
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void staleCompletionDoesNotAttemptAnotherMissingWrite() {
        CompletableFuture<Void> completion = new CompletableFuture<>();
        Instance starting = stopped.toBuilder().state(InstanceState.STARTING).revision(2L).build();
        Mockito.when(store.update(Mockito.any(), Mockito.any()))
                .thenReturn(CompletableFuture.completedFuture(starting))
                .thenReturn(CompletableFuture.failedFuture(new ConflictException("newer operation won")));
        Mockito.when(backend.start(starting)).thenReturn(completion);
        Assertions.assertThat(service.start(caller, startRequest()).revision()).isEqualTo(2L);
        completion.complete(null);
        Mockito.verify(store, Mockito.times(2)).update(Mockito.any(), Mockito.any());
    }

    @Test
    void synchronousBackendFailureRecordsMissingAgainstReservedRevision() {
        Instance starting = stopped.toBuilder().state(InstanceState.STARTING).revision(2L).build();
        Instance missing = starting.toBuilder().state(InstanceState.MISSING).build();
        Mockito.when(store.update(stopped, stopped.toBuilder().state(InstanceState.STARTING).build()))
                .thenReturn(CompletableFuture.completedFuture(starting));
        Mockito.when(store.update(starting, missing)).thenReturn(CompletableFuture.completedFuture(missing));
        Mockito.when(backend.start(starting)).thenThrow(new IllegalStateException("backend unavailable"));
        service.start(caller, startRequest());
        ArgumentCaptor<Instance> written = ArgumentCaptor.forClass(Instance.class);
        Mockito.verify(store).update(Mockito.eq(starting), written.capture());
        Assertions.assertThat(written.getValue().state()).isEqualTo(InstanceState.MISSING);
        Assertions.assertThat(written.getValue().revision()).isEqualTo(2L);
    }

    @Test
    void unresolvedCommandOutcomeKeepsTheReservationForStartupRecovery() {
        Instance starting = stopped.toBuilder().state(InstanceState.STARTING).revision(2L).build();
        Mockito.when(store.update(Mockito.any(), Mockito.any()))
                .thenReturn(CompletableFuture.completedFuture(starting));
        Mockito.when(backend.start(starting)).thenReturn(CompletableFuture.failedFuture(
                new ComputeOutcomeException("Docker state unavailable", null,
                        new IllegalStateException("inspect failed"))));

        service.start(caller, startRequest());

        Mockito.verify(store, Mockito.times(1)).update(Mockito.any(), Mockito.any());
    }

    @Test
    void wrappedCreateTransportTimeoutLeavesStartingForDiscovery() {
        Mockito.when(store.create(Mockito.any())).thenAnswer(call ->
                CompletableFuture.completedFuture(call.getArgument(0)));
        Mockito.when(backend.create(Mockito.any())).thenReturn(CompletableFuture.failedFuture(
                new IllegalStateException("Docker transport failed", new SocketTimeoutException("response lost"))));

        Instance created = service.create(caller, CreateInstanceRequest.builder().name("example").cpu(1).memory(8).build());

        Assertions.assertThat(created.state()).isEqualTo(InstanceState.STARTING);
        Mockito.verify(store).create(created);
        Mockito.verify(store, Mockito.never()).update(Mockito.any(), Mockito.any());
        Mockito.verify(backend, Mockito.never()).start(Mockito.any());
    }

    @Test
    void cancelledStopRetainsTheOriginalStopReservation() {
        Instance running = stopped.toBuilder().state(InstanceState.RUNNING).build();
        Instance stopping = running.toBuilder().state(InstanceState.STOPPING).revision(2L).build();
        Mockito.when(store.get("i-1")).thenReturn(CompletableFuture.completedFuture(Optional.of(running)));
        Mockito.when(store.update(Mockito.any(), Mockito.any())).thenReturn(CompletableFuture.completedFuture(stopping));
        CompletableFuture<Void> operation = new CompletableFuture<>();
        Mockito.when(backend.stop(stopping)).thenReturn(operation);

        service.stop(caller, StopInstanceRequest.builder().instanceId("i-1").build());
        operation.cancel(false);

        Mockito.verify(backend).stop(stopping);
        Mockito.verify(store, Mockito.times(1)).update(Mockito.any(), Mockito.any());
    }

    @Test
    void observedCommandOutcomeWritesTheActualStableState() {
        Instance starting = stopped.toBuilder().state(InstanceState.STARTING).revision(2L).build();
        Instance observedStopped = starting.toBuilder().state(InstanceState.STOPPED).build();
        Mockito.when(store.update(Mockito.any(), Mockito.any()))
                .thenReturn(CompletableFuture.completedFuture(starting))
                .thenReturn(CompletableFuture.completedFuture(observedStopped));
        Mockito.when(backend.start(starting)).thenReturn(CompletableFuture.failedFuture(
                new ComputeOutcomeException("Docker remained stopped", ComputeStatus.STOPPED,
                        new IllegalStateException("start timed out"))));

        service.start(caller, startRequest());

        ArgumentCaptor<Instance> written = ArgumentCaptor.forClass(Instance.class);
        Mockito.verify(store, Mockito.times(2)).update(Mockito.any(), written.capture());
        Assertions.assertThat(written.getAllValues().get(1).state()).isEqualTo(InstanceState.STOPPED);
    }

    @Test
    void backendDeletionFailureIsReturnedAndRetainsRecord() {
        Instance deleting = reserveDeletion();
        IllegalStateException failure = new IllegalStateException("delete failed");
        Mockito.when(backend.delete(deleting)).thenReturn(CompletableFuture.failedFuture(failure));
        Assertions.assertThatThrownBy(() -> service.delete(caller, deleteRequest())).isSameAs(failure);
        Mockito.verify(store, Mockito.never()).delete(Mockito.any());
    }

    @Test
    void recordDeletionFailureIsReturnedAfterBackendSuccess() {
        Instance deleting = reserveDeletion();
        Mockito.when(backend.delete(deleting)).thenReturn(CompletableFuture.completedFuture(null));
        ConflictException failure = new ConflictException("instance changed");
        Mockito.when(store.delete(deleting)).thenReturn(CompletableFuture.failedFuture(failure));
        Assertions.assertThatThrownBy(() -> service.delete(caller, deleteRequest())).isSameAs(failure);
    }

    private StartInstanceRequest startRequest() {
        return StartInstanceRequest.builder().instanceId("i-1").build();
    }

    private Instance reserveDeletion() {
        Instance deleting = stopped.toBuilder().state(InstanceState.DELETING).revision(2L).build();
        Mockito.when(store.update(Mockito.eq(stopped), Mockito.any()))
                .thenReturn(CompletableFuture.completedFuture(deleting));
        return deleting;
    }

    private DeleteInstanceRequest deleteRequest() {
        return DeleteInstanceRequest.builder().instanceId("i-1").build();
    }
}
