package jc121f1.services.instance;

import com.github.dockerjava.api.model.Container;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class InstanceReconcilerTest {
    private static final String ID = "i-test";
    private final DockerComputeBackend docker = Mockito.mock();
    private final InstanceStore store = Mockito.mock();
    private final EventBus events = Mockito.mock();
    private final LifecycleActivity activity = new LifecycleActivity();
    private final InstanceReconciler loop = new InstanceReconciler(store, docker, events, activity);
    private Instance current;

    @AfterEach
    void close() {
        loop.close();
    }

    private void fixture(InstanceState intent, ComputeStatus status) {
        current = Instance.builder().id(ID).accountId("owner").revision(7L).state(intent).build();
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of(current)));
        Mockito.when(store.get(ID, true)).thenAnswer(call -> CompletableFuture.completedFuture(Optional.of(current)));
        Mockito.when(store.update(Mockito.any(), Mockito.any())).thenAnswer(call -> {
            assertThat((Instance) call.getArgument(0)).isEqualTo(current);
            Instance next = call.getArgument(1);
            current = next.toBuilder().revision(current.revision() + 1).build();
            return CompletableFuture.completedFuture(current);
        });
        DockerContainer item = DockerContainer.builder().id("cid").instanceId(ID).status(status).build();
        Mockito.when(docker.inventory()).thenReturn(new DockerInventory(
                status == ComputeStatus.MISSING ? Map.of() : Map.of(ID, item), Set.of()));
        Mockito.when(docker.create(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(docker.start(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(docker.stop(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(docker.delete(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
    }

    @ParameterizedTest
    @CsvSource({
            "RUNNING,MISSING,RUNNING,RECREATE",
            "RUNNING,STOPPED,RUNNING,START",
            "STARTING,RUNNING,RUNNING,COMPLETE",
            "STARTING,MISSING,RUNNING,RECREATE",
            "STARTING,STOPPED,RUNNING,START",
            "STOPPED,RUNNING,STOPPED,STOP",
            "STOPPING,RUNNING,STOPPED,STOP",
            "STOPPING,STOPPED,STOPPED,COMPLETE",
            "STOPPING,MISSING,MISSING,COMPLETE",
            "STOPPED,MISSING,MISSING,COMPLETE"
    })
    void repairs(InstanceState intent, ComputeStatus status, InstanceState result, Action action) {
        fixture(intent, status);
        loop.runOnce();
        assertThat(current.state()).isEqualTo(result);
        assertThat(current.revision()).isEqualTo(intent.isTransitioning() ? 8L : 9L);
        Mockito.verify(docker, Mockito.times(action == Action.RECREATE ? 1 : 0)).create(Mockito.any());
        Mockito.verify(docker, Mockito.times(action == Action.RECREATE || action == Action.START ? 1 : 0))
                .start(Mockito.any());
        Mockito.verify(docker, Mockito.times(action == Action.STOP ? 1 : 0)).stop(Mockito.any());
        Mockito.verify(docker, Mockito.never()).delete(Mockito.any());
        Mockito.verify(events).publish(new InstanceRepairEvent(ID, intent, status, result, action));
    }

    @ParameterizedTest
    @CsvSource({"STARTING,RUNNING", "RUNNING,STOPPED", "STOPPED,RUNNING", "DELETING,RUNNING"})
    void quarantinesWrongBuildBeforeAnyRepair(InstanceState intent, ComputeStatus status) {
        fixture(intent, status);
        current = current.toBuilder().imageDigest("sha256:" + "a".repeat(64)).build();
        Container replacement = Mockito.mock(Container.class);
        Mockito.when(replacement.getLabels()).thenReturn(Map.of(DockerComputeBackend.INSTANCE_LABEL_KEY, ID));
        Mockito.when(replacement.getNames()).thenReturn(new String[] {"/MiniCloud-" + ID});
        Mockito.when(replacement.getId()).thenReturn("replacement");
        Mockito.when(replacement.getState()).thenReturn(status == ComputeStatus.RUNNING ? "running" : "exited");
        Mockito.when(replacement.getImageId()).thenReturn("sha256:" + "b".repeat(64));
        DockerInventory inventory = DockerInventory.from(List.of(replacement));
        assertThat(inventory.owned().get(ID).getImageId()).isEqualTo(replacement.getImageId());
        Mockito.when(docker.inventory()).thenReturn(inventory);
        loop.runOnce();
        Mockito.verify(docker).inventory();
        Mockito.verify(docker).refreshMapping(Mockito.eq(ID),
                Mockito.argThat(container -> container.getStatus() == ComputeStatus.IMAGE_MISMATCH));
        Mockito.verifyNoMoreInteractions(docker);
        Mockito.verify(store, Mockito.never()).update(Mockito.any(), Mockito.any());
        Mockito.verify(store, Mockito.never()).delete(Mockito.any());
        Mockito.verify(events).publish(new InstanceRepairEvent(ID, intent,
                ComputeStatus.IMAGE_MISMATCH, null, Action.QUARANTINE));
    }

    @Test
    void legacyMissingRowRecoversOnlyAfterVerifiedHealthyOwnershipWithoutRestart() {
        fixture(InstanceState.MISSING, ComputeStatus.RUNNING);
        Mockito.when(docker.canRecoverMissing(current)).thenReturn(false, true);
        loop.runOnce();
        assertThat(current.state()).isEqualTo(InstanceState.MISSING);
        Mockito.verifyNoInteractions(events);
        loop.runOnce();
        assertThat(current.state()).isEqualTo(InstanceState.RUNNING);
        assertThat(current.revision()).isEqualTo(8L);
        Mockito.verify(docker, Mockito.never()).start(Mockito.any());
        Mockito.verify(docker, Mockito.never()).create(Mockito.any());
        Mockito.verify(docker, Mockito.never()).delete(Mockito.any());
    }

    @Test
    void runningPortDriftQuarantinesOnlyAConfirmedMismatch() {
        fixture(InstanceState.RUNNING, ComputeStatus.RUNNING);
        current = current.toBuilder().containerPort(80).assignedHostPort(51234).build();
        Mockito.when(docker.verifyPublication(current))
                .thenReturn(CompletableFuture.completedFuture(null))
                .thenReturn(CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException()))
                .thenReturn(CompletableFuture.failedFuture(
                        new jc121f1.services.instance.compute.PortAllocator.PublicationMismatch()));
        loop.runOnce();
        loop.runOnce();
        assertThat(current.revision()).isEqualTo(7L);
        Mockito.verifyNoInteractions(events);
        loop.runOnce();
        assertThat(current.state()).isEqualTo(InstanceState.MISSING);
        assertThat(current.assignedHostPort()).isEqualTo(51234);
        Mockito.verify(events).publish(new InstanceRepairEvent(ID, InstanceState.RUNNING, ComputeStatus.RUNNING,
                InstanceState.MISSING, Action.QUARANTINE));
        Mockito.verify(docker, Mockito.never()).stop(Mockito.any());
        Mockito.verify(docker, Mockito.never()).delete(Mockito.any());
    }

    @Test
    void interruptedPublishedStartNeedsALiveBindingBeforeCompletion() {
        fixture(InstanceState.STARTING, ComputeStatus.RUNNING);
        current = current.toBuilder().containerPort(80).assignedHostPort(51234).build();
        Mockito.when(docker.verifyPublication(current))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("unverified")))
                .thenReturn(CompletableFuture.completedFuture(null));
        loop.runOnce();
        assertThat(current.state()).isEqualTo(InstanceState.STARTING);
        loop.runOnce();
        assertThat(current.state()).isEqualTo(InstanceState.RUNNING);
        Mockito.verify(docker, Mockito.never()).stop(Mockito.any());
        Mockito.verify(docker, Mockito.never()).delete(Mockito.any());
    }

    @Test
    void confirmedRollbackDuringRepairPreservesTheStoppedAllocation() {
        fixture(InstanceState.STARTING, ComputeStatus.STOPPED);
        current = current.toBuilder().containerPort(80).assignedHostPort(51234).build();
        Mockito.when(docker.start(current)).thenReturn(CompletableFuture.failedFuture(
                new jc121f1.services.instance.compute.PortAllocator.BindConflict()));
        loop.runOnce();
        assertThat(current.state()).isEqualTo(InstanceState.STOPPED);
        assertThat(current.assignedHostPort()).isEqualTo(51234);
        Mockito.verify(docker, Mockito.never()).delete(Mockito.any());
    }

    @Test
    void completesExplicitDeletionOnlyAfterDocker() {
        fixture(InstanceState.DELETING, ComputeStatus.RUNNING);
        Mockito.when(store.delete(current)).thenReturn(CompletableFuture.completedFuture(null));
        loop.runOnce();
        var order = Mockito.inOrder(docker, store);
        order.verify(docker).delete(current);
        order.verify(store).delete(current);
        Mockito.verify(events).publish(new InstanceRepairEvent(ID, current.state(),
                ComputeStatus.RUNNING, null, Action.DELETE));
    }

    @Test
    void quarantinesOrphanWithoutMutatingDocker() {
        fixture(InstanceState.DELETING, ComputeStatus.RUNNING);
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of()));
        Mockito.when(store.get(ID, true)).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        loop.runOnce();
        Mockito.verify(docker).inventory();
        Mockito.verify(docker).refreshMapping(ID, null);
        Mockito.verifyNoMoreInteractions(docker);
        Mockito.verify(events).publish(new InstanceRepairEvent(ID, null, ComputeStatus.RUNNING,
                null, Action.QUARANTINE));
    }

    @Test
    void avoidsActiveAndOverlappingApiRequests() {
        fixture(InstanceState.STARTING, ComputeStatus.MISSING);
        activity.enter(ID);
        loop.runOnce();
        activity.leave(ID);
        Mockito.when(docker.inventory()).thenAnswer(call -> {
            activity.enter(ID);
            activity.leave(ID);
            return new DockerInventory(Map.of(), Set.of());
        });
        loop.runOnce();
        Mockito.verify(docker, Mockito.never()).create(Mockito.any());
        Mockito.verifyNoInteractions(events);
    }

    @Test
    void staleReservationPreventsBackendCommand() {
        fixture(InstanceState.RUNNING, ComputeStatus.MISSING);
        Mockito.doReturn(CompletableFuture.failedFuture(new IllegalStateException("stale revision")))
                .when(store).update(Mockito.eq(current), Mockito.any());
        loop.runOnce();
        Mockito.verify(store).update(Mockito.eq(current), Mockito.any());
        Mockito.verify(docker, Mockito.never()).create(Mockito.any());
        Mockito.verify(docker, Mockito.never()).start(Mockito.any());
        Mockito.verifyNoInteractions(events);
    }

    @Test
    void retriesAfterOutagesAndLostCommandResponse() {
        fixture(InstanceState.RUNNING, ComputeStatus.STOPPED);
        Mockito.when(store.list()).thenThrow(new IllegalStateException())
                .thenReturn(CompletableFuture.completedFuture(List.of(current)));
        DockerInventory observed = docker.inventory();
        Mockito.when(docker.inventory()).thenThrow(new IllegalStateException()).thenReturn(observed);
        Mockito.when(docker.start(Mockito.any())).thenReturn(CompletableFuture.failedFuture(new IllegalStateException()))
                .thenReturn(CompletableFuture.completedFuture(null));
        loop.runOnce();
        loop.runOnce();
        assertThat(current.revision()).isEqualTo(7L);
        loop.runOnce();
        assertThat(current.state()).isEqualTo(InstanceState.STARTING);
        Mockito.verifyNoInteractions(events);
        loop.runOnce();
        assertThat(current.state()).isEqualTo(InstanceState.RUNNING);
    }

    @ParameterizedTest
    @CsvSource({"DELETING", "STARTING", "STOPPED"})
    void closeDuringMappingPreventsCommandsAndReservations(InstanceState intent) {
        fixture(intent, ComputeStatus.RUNNING);
        Mockito.doAnswer(call -> {
            loop.close();
            return null;
        }).when(docker).refreshMapping(Mockito.eq(ID), Mockito.any());
        loop.runOnce();
        Mockito.verify(docker).refreshMapping(Mockito.eq(ID), Mockito.any());
        Mockito.verify(docker, Mockito.never()).delete(Mockito.any());
        Mockito.verify(store, Mockito.never()).delete(Mockito.any());
        Mockito.verify(store, Mockito.never()).update(Mockito.any(), Mockito.any());
        Mockito.verifyNoInteractions(events);
    }

    @Test
    void closeDuringCreatePreventsFollowUpCommandsAndNewPasses() {
        fixture(InstanceState.STARTING, ComputeStatus.MISSING);
        Mockito.when(docker.create(current)).thenAnswer(call -> {
            loop.close();
            return CompletableFuture.completedFuture(null);
        });
        loop.runOnce();
        loop.runOnce();
        Mockito.verify(docker).inventory();
        Mockito.verify(docker, Mockito.never()).start(Mockito.any());
        Mockito.verifyNoInteractions(events);
    }

    @Test
    void rejectsUnlabelledMismatchedPausedAndDuplicateContainers() {
        fixture(InstanceState.DELETING, ComputeStatus.RUNNING);
        Container owned = container(ID, "running");
        assertThat(DockerInventory.from(List.of(owned)).owned()).containsKey(ID);
        for (var candidates : List.of(List.of(container(null, "running")), List.of(container("other", "running")),
                List.of(container(ID, "paused")), List.of(owned, container(ID, "running")))) {
            DockerInventory snapshot = DockerInventory.from(candidates);
            assertThat(snapshot.blocked()).contains(ID);
            assertThat(snapshot.owned()).isEmpty();
            Mockito.when(docker.inventory()).thenReturn(snapshot);
            loop.runOnce();
        }
        Mockito.verify(docker, Mockito.never()).delete(Mockito.any());
        Mockito.verify(store, Mockito.never()).delete(Mockito.any());
        Mockito.verifyNoInteractions(events);
    }

    private Container container(String label, String state) {
        Container item = Mockito.mock();
        Mockito.when(item.getId()).thenReturn("cid");
        Mockito.when(item.getNames()).thenReturn(new String[]{"/MiniCloud-" + ID});
        Mockito.when(item.getState()).thenReturn(state);
        Mockito.when(item.getLabels()).thenReturn(label == null ? Map.of()
                : Map.of(DockerComputeBackend.INSTANCE_LABEL_KEY, label));
        return item;
    }
}
