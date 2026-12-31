package jc121f1.service.instance.compute.docker;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.command.InfoCmd;
import com.github.dockerjava.api.exception.InternalServerErrorException;
import com.github.dockerjava.api.model.Info;
import com.github.dockerjava.api.model.ContainerConfig;
import jc121f1.model.instance.api.request.GetInstanceRequest;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.NetworkSettings;
import com.github.dockerjava.api.model.Ports;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.InspectImageCmd;
import com.github.dockerjava.api.command.InspectImageResponse;
import com.github.dockerjava.api.command.PullImageCmd;
import com.github.dockerjava.api.command.PullImageResultCallback;
import com.github.dockerjava.api.command.ListContainersCmd;
import com.github.dockerjava.api.command.LogContainerCmd;
import com.github.dockerjava.api.command.HealthState;
import com.github.dockerjava.api.command.InspectContainerCmd;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.RemoveContainerCmd;
import com.github.dockerjava.api.command.StartContainerCmd;
import com.github.dockerjava.api.command.StopContainerCmd;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.Event;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.StreamType;
import jc121f1.annotations.MiniCloudTest;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.instance.api.request.CreateInstanceRequest;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.PortAllocator;
import jc121f1.services.instance.exceptions.ValidationException;
import jc121f1.services.instance.store.InstanceStore;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.InstanceDiagnostics;
import jc121f1.model.instance.InstanceDiagnostics.Outcome;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.ReadinessReason;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.compute.docker.DockerContainerEvent;
import jc121f1.services.instance.compute.docker.DockerEventListener;
import jc121f1.services.instance.compute.docker.EventAction;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.events.InstanceHealthEvent;
import org.assertj.core.api.Assertions;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import jc121f1.services.instance.compute.ComputeOutcomeException;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.util.List;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

//CHECKSTYLE:OFF
import static jc121f1.services.instance.compute.docker.DockerComputeBackend.INSTANCE_LABEL_KEY;
//CHECKSTYLE:ON
@MiniCloudTest
public class DockerComputeBackendTest {

    private static final String INSTANCE_ID = "i-123";
    private static final String CONTAINER_ID = "container-123";
    private static final int CPU = 2;
    private static final int MEMORY = 1024;

    @Mock
    private DockerClient dockerClient;

    @Mock
    private DockerEventListener eventListener;

    @Mock
    private Instance instance;

    @Mock
    private CreateContainerCmd createContainerCmd;

    @Mock
    private CreateContainerResponse createContainerResponse;

    @Mock
    private StartContainerCmd startContainerCmd;

    @Mock
    private StopContainerCmd stopContainerCmd;

    @Mock
    private RemoveContainerCmd removeContainerCmd;

    @Mock
    private ListContainersCmd listContainersCmd;

    @Mock
    private InspectContainerCmd inspectContainerCmd;

    @Mock
    private InspectContainerResponse inspectContainerResponse;

    @Mock
    private InspectContainerResponse.ContainerState inspectContainerState;

    @Mock
    private EventBus eventBus;

    private Executor executor;

    private DockerComputeBackend computeBackend;

    @BeforeEach
    void setup() {
        executor = Executors.newVirtualThreadPerTaskExecutor();
        Mockito.when(dockerClient.listContainersCmd()).thenReturn(listContainersCmd);
        Mockito.when(listContainersCmd.withShowAll(true)).thenReturn(listContainersCmd);
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of());
        Mockito.lenient().when(dockerClient.inspectContainerCmd(Mockito.anyString())).thenReturn(inspectContainerCmd);
        Mockito.lenient().when(inspectContainerCmd.exec()).thenReturn(inspectContainerResponse);
        Mockito.lenient().when(inspectContainerResponse.getState()).thenReturn(inspectContainerState);
        Mockito.lenient().when(inspectContainerState.getRunning()).thenReturn(false);

        Mockito.lenient().when(instance.id()).thenReturn(INSTANCE_ID);
        Mockito.lenient().when(instance.cpu()).thenReturn(CPU);
        Mockito.lenient().when(instance.containerPort()).thenReturn(null);
        Mockito.lenient().when(instance.memoryInBytes()).thenReturn((long) MEMORY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"running", "exited"})
    void mismatchedReplacementIsNotTrustedOrModified(String state) {
        Container replacement = createDockerContainer(INSTANCE_ID, CONTAINER_ID, state);
        Mockito.when(replacement.getImageId()).thenReturn("sha256:" + "b".repeat(64));
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of(replacement));
        Instance row = Instance.builder().id(INSTANCE_ID).imageDigest("sha256:" + "a".repeat(64)).build();
        var backend = newBackend();
        Assertions.assertThatThrownBy(() -> backend.start(row)).isInstanceOf(ComputeOutcomeException.class);
        Assertions.assertThat(backend.describeStatuses(List.of(row)))
                .containsEntry(INSTANCE_ID, ComputeStatus.IMAGE_MISMATCH);
        Assertions.assertThatThrownBy(() -> backend.stop(row)).isInstanceOf(ComputeOutcomeException.class);
        Assertions.assertThatThrownBy(() -> backend.delete(row)).isInstanceOf(ComputeOutcomeException.class);
        Mockito.verify(dockerClient, Mockito.never()).startContainerCmd(Mockito.anyString());
        Mockito.verify(dockerClient, Mockito.never()).stopContainerCmd(Mockito.anyString());
        Mockito.verify(dockerClient, Mockito.never()).removeContainerCmd(Mockito.anyString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void occupiedPublishedPortNeverTriggersDockerStart(boolean running) throws Exception {
        // Simulate stale startup inventory. The fresh inspection determines who holds the port.
        var container = createDockerContainer(INSTANCE_ID, CONTAINER_ID, running ? "exited" : "running");
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of(container));
        Mockito.doReturn(running).when(inspectContainerState).getRunning();
        try (var listener = new java.net.ServerSocket(); var backend = newBackend()) {
            listener.bind(new java.net.InetSocketAddress("127.0.0.1", 0));
            Instance row = Instance.builder().id(INSTANCE_ID).containerPort(80)
                    .assignedHostPort(listener.getLocalPort()).build();
            if (running) {
                network(new Ports(ExposedPort.tcp(80), Ports.Binding.bindIpAndPort("127.0.0.1", row.assignedHostPort())));
                Assertions.assertThat(backend.start(row).join()).isNull();
            } else {
                Assertions.assertThatThrownBy(() -> backend.start(row).join())
                        .hasRootCauseInstanceOf(PortAllocator.BindConflict.class);
            }
            Mockito.verify(dockerClient, Mockito.times(running ? 2 : 1)).inspectContainerCmd(CONTAINER_ID);
            Mockito.verify(dockerClient, Mockito.never()).startContainerCmd(Mockito.anyString());
            Mockito.verify(eventListener, Mockito.never()).waitFor(CONTAINER_ID, EventAction.START);
        }
    }

    @Test
    void diagnosticsKeepTheNewestRecordsWithinBothLimits() {
        existingContainer("exited");
        exited(17L, "2026-12-30T10:00:00Z");
        LogContainerCmd command = logs(frame(StreamType.STDOUT, "2026-12-30T10:00:01.100000000Z old\n"),
                frame(StreamType.STDERR, "2026-12-30T10:00:01.200000000Z two words\n"),
                frame(StreamType.STDOUT, "2026-12-30T10:00:01.300000000Z \n"));
        var row = Instance.builder().id(INSTANCE_ID).build();
        var backend = newBackend();

        InstanceDiagnostics result = backend.readDiagnostics(row, 2, null);
        Assertions.assertThat(result.outcome()).isEqualTo(Outcome.EXITED);
        Assertions.assertThat(result.exitCode()).isEqualTo(17);
        Assertions.assertThat(result.logsAvailable()).isTrue();
        Assertions.assertThat(result.truncated()).isTrue();
        Assertions.assertThat(result.entries()).containsExactly(
                new InstanceDiagnostics.LogEntry("2026-12-30T10:00:01.200000000Z", "stderr", "two words"),
                new InstanceDiagnostics.LogEntry("2026-12-30T10:00:01.300000000Z", "stdout", ""));
        Mockito.verify(command).withTail(3);
        Mockito.verify(command, Mockito.never()).withSince(Mockito.anyInt());

        // Docker filters by whole seconds. The remainder must not return older records.
        InstanceDiagnostics recent = backend.readDiagnostics(row, 2, Instant.parse("2026-12-30T10:00:01.200Z"));
        Assertions.assertThat(recent.entries()).hasSize(2);
        Assertions.assertThat(recent.truncated()).isFalse();
        Mockito.verify(command).withSince((int) Instant.parse("2026-12-30T10:00:01Z").getEpochSecond());

        String large = "2026-12-30T10:00:01Z " + "x".repeat(16_000);
        logs(java.util.stream.IntStream.range(0, 40).mapToObj(i -> frame(StreamType.STDOUT, large))
                .toArray(Frame[]::new));
        InstanceDiagnostics bounded = backend.readDiagnostics(row, 1000, null);
        Assertions.assertThat(bounded.truncated()).isTrue();
        Assertions.assertThat(bounded.entries()).hasSize(256 * 1024 / large.length());
    }

    @Test
    void diagnosticsDistinguishProcessOutcomes() {
        existingContainer("exited");
        var row = Instance.builder().id(INSTANCE_ID).build();
        var backend = newBackend();
        logs();
        exited(127L, "0001-01-01T00:00:00Z");
        Assertions.assertThat(backend.readDiagnostics(row, 1, null).outcome()).isEqualTo(Outcome.START_FAILED);
        exited(0L, "0001-01-01T00:00:00Z");
        InstanceDiagnostics unstarted = backend.readDiagnostics(row, 1, null);
        Assertions.assertThat(unstarted.outcome()).isEqualTo(Outcome.NOT_STARTED);
        Assertions.assertThat(unstarted.exitCode()).isNull();
        exited(137L, "2026-12-30T10:00:00Z");
        Mockito.doReturn(true).when(inspectContainerState).getOOMKilled();
        Assertions.assertThat(backend.readDiagnostics(row, 1, null).outcome()).isEqualTo(Outcome.OUT_OF_MEMORY);
        Mockito.doReturn(true).when(inspectContainerState).getRunning();
        InstanceDiagnostics running = backend.readDiagnostics(row, 1, null);
        Assertions.assertThat(running.outcome()).isEqualTo(Outcome.RUNNING);
        Assertions.assertThat(running.exitCode()).isNull();
        Assertions.assertThat(running.logsAvailable()).isTrue();
        Assertions.assertThat(running.entries()).isEmpty();
        Mockito.when(inspectContainerCmd.exec()).thenThrow(new NotFoundException("synthetic-detail"));
        Assertions.assertThat(backend.readDiagnostics(row, 1, null).outcome()).isEqualTo(Outcome.NO_CONTAINER);
        Assertions.assertThat(backend.readDiagnostics(Instance.builder().id("i-other").build(), 1, null).outcome())
                .isEqualTo(Outcome.NO_CONTAINER);
    }

    @Test
    void diagnosticsWithholdForeignBuildsAndDockerErrors() {
        existingContainer("exited");
        exited(1L, "2026-12-30T10:00:00Z");
        var backend = newBackend();
        LogContainerCmd command = logs();
        Mockito.doThrow(new InternalServerErrorException("synthetic-detail")).when(command).exec(Mockito.any());
        InstanceDiagnostics unreadable = backend.readDiagnostics(Instance.builder().id(INSTANCE_ID).build(), 1, null);
        Assertions.assertThat(unreadable.logsAvailable()).isFalse();
        Assertions.assertThat(unreadable.exitCode()).isEqualTo(1);
        Assertions.assertThat(unreadable.toString()).doesNotContain("synthetic-detail");

        Mockito.clearInvocations(dockerClient);
        InstanceDiagnostics mismatched = backend.readDiagnostics(Instance.builder().id(INSTANCE_ID)
                .imageDigest("sha256:" + "a".repeat(64)).build(), 1, null);
        Assertions.assertThat(mismatched.outcome()).isEqualTo(Outcome.IMAGE_MISMATCH);
        Assertions.assertThat(mismatched.exitCode()).isNull();
        Mockito.verify(dockerClient, Mockito.never()).logContainerCmd(Mockito.anyString());
    }

    private void existingContainer(String state) {
        Container container = createDockerContainer(INSTANCE_ID, CONTAINER_ID, state);
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of(container));
    }

    private void exited(long code, String startedAt) {
        Mockito.lenient().doReturn(code).when(inspectContainerState).getExitCodeLong();
        Mockito.lenient().doReturn(startedAt).when(inspectContainerState).getStartedAt();
    }

    private LogContainerCmd logs(Frame... frames) {
        LogContainerCmd command = Mockito.mock(LogContainerCmd.class, Mockito.withSettings().strictness(
                org.mockito.quality.Strictness.LENIENT).defaultAnswer(Mockito.RETURNS_SELF));
        Mockito.doReturn(command).when(dockerClient).logContainerCmd(CONTAINER_ID);
        Mockito.doAnswer(call -> {
            ResultCallback<Frame> callback = call.getArgument(0);
            for (Frame frame : frames) {
                callback.onNext(frame);
            }
            callback.onComplete();
            return callback;
        }).when(command).exec(Mockito.any());
        return command;
    }

    private static Frame frame(StreamType stream, String record) {
        return new Frame(stream, record.getBytes(StandardCharsets.UTF_8));
    }

    private void network(Ports ports) {
        NetworkSettings settings = Mockito.mock(NetworkSettings.class);
        Mockito.when(inspectContainerResponse.getNetworkSettings()).thenReturn(settings);
        Mockito.when(settings.getPorts()).thenReturn(ports);
    }

    @Test
    void existingRunningContainerWithIncorrectBindingIsNeverStoppedOrAccepted() throws Exception {
        var container = createDockerContainer(INSTANCE_ID, CONTAINER_ID, "running");
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of(container));
        Mockito.doReturn(true).when(inspectContainerState).getRunning();
        var row = Instance.builder().id(INSTANCE_ID).containerPort(80).assignedHostPort(51234).build();
        var expected = Ports.Binding.bindIpAndPort("127.0.0.1", 51234);
        try (var backend = newBackend()) {
            for (Ports ports : List.of(new Ports(), new Ports(ExposedPort.udp(80), expected),
                    new Ports(ExposedPort.tcp(81), expected),
                    new Ports(ExposedPort.tcp(80), Ports.Binding.bindIpAndPort("0.0.0.0", 51234)),
                    new Ports(ExposedPort.tcp(80), Ports.Binding.bindIpAndPort("127.0.0.1", 51235)))) {
                network(ports);
                Assertions.assertThatThrownBy(() -> backend.start(row).join())
                        .hasRootCauseInstanceOf(ComputeOutcomeException.class);
                Assertions.assertThatThrownBy(() -> backend.verifyPublication(row).join())
                        .hasRootCauseInstanceOf(ComputeOutcomeException.class);
            }
            Mockito.verify(dockerClient, Mockito.never()).startContainerCmd(Mockito.anyString());
            Mockito.verify(dockerClient, Mockito.never()).stopContainerCmd(Mockito.anyString());
            Mockito.verify(dockerClient, Mockito.never()).removeContainerCmd(Mockito.anyString());
        }
    }

    @Test
    void retryAfterLateBindRejectionStopsOnlyOurStartWhenTheLiveMappingIsMissing() throws Exception {
        int port;
        try (var probe = new java.net.ServerSocket()) {
            probe.bind(new java.net.InetSocketAddress("127.0.0.1", 0));
            port = probe.getLocalPort();
        }
        var row = Instance.builder().id(INSTANCE_ID).containerPort(80).assignedHostPort(port).build();
        var container = createDockerContainer(INSTANCE_ID, CONTAINER_ID, "exited");
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of(container));
        var running = new java.util.concurrent.atomic.AtomicBoolean();
        Mockito.doAnswer(call -> running.get()).when(inspectContainerState).getRunning();
        var timeout = new CompletableFuture<Event>();
        var signal = CompletableFuture.completedFuture(Mockito.mock(Event.class));
        Mockito.when(eventListener.waitFor(CONTAINER_ID, EventAction.START)).thenReturn(timeout).thenReturn(signal);
        Mockito.when(eventListener.waitFor(CONTAINER_ID, EventAction.DIE)).thenReturn(signal);
        Mockito.when(dockerClient.startContainerCmd(CONTAINER_ID)).thenReturn(startContainerCmd);
        Mockito.when(dockerClient.stopContainerCmd(CONTAINER_ID)).thenReturn(stopContainerCmd);
        Mockito.doAnswer(call -> {
            timeout.completeExceptionally(new java.util.concurrent.TimeoutException());
            throw new InternalServerErrorException("bind: address already in use");
        }).doAnswer(call -> {
            running.set(true);
            return null;
        }).when(startContainerCmd).exec();
        Mockito.doAnswer(call -> {
            running.set(false);
            return null;
        }).when(stopContainerCmd).exec();
        network(new Ports());
        try (var backend = newBackend()) {
            Assertions.assertThatThrownBy(() -> backend.start(row).join())
                    .hasRootCauseInstanceOf(PortAllocator.BindConflict.class);
            Mockito.verifyNoInteractions(stopContainerCmd);
            Assertions.assertThatThrownBy(() -> backend.start(row).join())
                    .hasRootCauseInstanceOf(PortAllocator.BindConflict.class);
            Mockito.verify(stopContainerCmd).exec();
            Assertions.assertThat(running.get()).isFalse();
            network(new Ports(ExposedPort.tcp(80), Ports.Binding.bindIpAndPort("127.0.0.1", port)));
            backend.start(row).join();
            Assertions.assertThat(running.get()).isTrue();
            Mockito.verify(dockerClient, Mockito.never()).removeContainerCmd(Mockito.anyString());
        }
    }

    @Test
    void readinessRequiresHealthyInspectionAndMatchingPublication() throws Exception {
        var container = createDockerContainer(INSTANCE_ID, CONTAINER_ID, "running");
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of(container));
        Mockito.doReturn(true).when(inspectContainerState).getRunning();
        Instance row = Instance.builder().id(INSTANCE_ID).state(InstanceState.RUNNING).build();
        try (var backend = newBackend()) {
            Assertions.assertThat(backend.inspectReadiness(row)).isEqualTo(ReadinessReason.NO_HEALTH_CHECK);
            HealthState health = Mockito.mock(HealthState.class);
            Mockito.when(inspectContainerState.getHealth()).thenReturn(health);
            Mockito.when(health.getStatus()).thenReturn("starting", "unhealthy", "healthy", "sensitive output");
            Assertions.assertThat(backend.inspectReadiness(row)).isEqualTo(ReadinessReason.STARTING);
            Assertions.assertThat(backend.inspectReadiness(row)).isEqualTo(ReadinessReason.UNHEALTHY);
            Assertions.assertThat(backend.inspectReadiness(row)).isEqualTo(ReadinessReason.HEALTHY);
            Assertions.assertThat(backend.inspectReadiness(row)).isEqualTo(ReadinessReason.OBSERVATION_UNAVAILABLE);
            var published = row.toBuilder().containerPort(80).assignedHostPort(51234).build();
            network(new Ports());
            Assertions.assertThat(backend.inspectReadiness(published)).isEqualTo(ReadinessReason.PORT_MISMATCH);
            Mockito.doReturn(false).when(inspectContainerState).getRunning();
            Mockito.when(inspectContainerState.getExitCodeLong()).thenReturn(17L);
            Assertions.assertThat(backend.inspectReadiness(row.toBuilder().state(InstanceState.STOPPED).build()))
                    .isEqualTo(ReadinessReason.FAILED);
        }
    }

    @Test
    void legacyRecoveryRequiresMatchingIdentityImageBindingAndSuccessfulLatestCheck() throws Exception {
        String digest = "sha256:" + "a".repeat(64);
        var container = createDockerContainer(INSTANCE_ID, CONTAINER_ID, "running");
        Mockito.when(container.getImageId()).thenReturn(digest);
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of(container));
        Mockito.doReturn(true).when(inspectContainerState).getRunning();
        var health = Mockito.mock(HealthState.class);
        Mockito.when(inspectContainerState.getHealth()).thenReturn(health);
        Mockito.when(health.getStatus()).thenReturn("healthy");
        Mockito.when(health.getFailingStreak()).thenReturn(1, 0);
        var config = Mockito.mock(ContainerConfig.class);
        Mockito.when(inspectContainerResponse.getImageId()).thenReturn(digest);
        Mockito.when(inspectContainerResponse.getConfig()).thenReturn(config);
        Mockito.when(inspectContainerResponse.getId()).thenReturn(CONTAINER_ID);
        Mockito.when(inspectContainerResponse.getName()).thenReturn("/MiniCloud-" + INSTANCE_ID);
        Mockito.when(config.getLabels()).thenReturn(Map.of(INSTANCE_LABEL_KEY, INSTANCE_ID));
        var row = Instance.builder().id(INSTANCE_ID).accountId("a-1").imageDigest(digest)
                .state(InstanceState.MISSING).containerPort(80).assignedHostPort(51234).build();
        network(new Ports(ExposedPort.tcp(80), Ports.Binding.bindIpAndPort("127.0.0.1", 51234)));
        try (var backend = newBackend()) {
            Assertions.assertThat(backend.inspectReadiness(row.toBuilder().state(InstanceState.RUNNING).build()))
                    .isEqualTo(ReadinessReason.UNHEALTHY);
            Assertions.assertThat(backend.canRecoverMissing(row)).isTrue();
            Assertions.assertThat(backend.canRecoverMissing(row.toBuilder().stopRequested(true).build())).isFalse();
            Assertions.assertThat(backend.canRecoverMissing(row.toBuilder().imageDigest("wrong").build())).isFalse();
            Assertions.assertThat(backend.canRecoverMissing(row.toBuilder().assignedHostPort(51235).build())).isFalse();
            Mockito.when(config.getLabels()).thenReturn(Map.of(INSTANCE_LABEL_KEY, "i-other"));
            Assertions.assertThat(backend.canRecoverMissing(row)).isFalse();
        }
    }

    @Test
    void dieWhileConfirmingMetadataInvalidatesAlreadyHealthyInspection() throws Exception {
        var container = createDockerContainer(INSTANCE_ID, CONTAINER_ID, "running");
        Mockito.when(listContainersCmd.exec()).thenReturn(List.of(container));
        Mockito.doReturn(true, false).when(inspectContainerState).getRunning();
        var health = Mockito.mock(HealthState.class);
        Mockito.when(inspectContainerState.getHealth()).thenReturn(health);
        Mockito.when(health.getStatus()).thenReturn("healthy");
        var row = Instance.builder().id(INSTANCE_ID).accountId("a-test").revision(1L).state(InstanceState.RUNNING).build();
        var store = Mockito.mock(InstanceStore.class);
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of()));
        Mockito.when(store.get(INSTANCE_ID)).thenReturn(CompletableFuture.completedFuture(java.util.Optional.of(row)));
        var pending = new CompletableFuture<java.util.Optional<Instance>>();
        Mockito.when(store.get(INSTANCE_ID, true)).thenReturn(pending);
        try (var backend = newBackend();
                var service = new InstanceServiceImpl(java.time.Clock.systemUTC(), backend, eventBus,
                        store, Mockito.mock(AuthorizationService.class))) {
            service.initialize();
            var caller = new AuthenticatedSession("a-test", "u-test", Session.SubjectType.USER);
            var result = CompletableFuture.supplyAsync(() -> service.get(caller, new GetInstanceRequest(INSTANCE_ID, null)));
            Mockito.verify(store, Mockito.timeout(2000)).get(INSTANCE_ID, true);
            dockerEventConsumer().accept(new DockerContainerEvent(CONTAINER_ID, EventAction.DIE));
            Awaitility.await().untilAsserted(() -> Assertions.assertThat(backend.describeStatuses(List.of(row)))
                    .containsEntry(INSTANCE_ID, ComputeStatus.STOPPED));
            pending.complete(java.util.Optional.of(row));
            Assertions.assertThat(result.join().readiness()).isEqualTo("UNKNOWN");
        } finally {
            pending.complete(java.util.Optional.empty());
        }
    }

    @Test
    void oversizedCpuFailsBeforePullOrReservation() throws Exception {
        InstanceStore store = Mockito.mock(InstanceStore.class);
        Mockito.when(store.list()).thenReturn(CompletableFuture.completedFuture(List.of()));
        var info = Mockito.mock(InfoCmd.class);
        Mockito.when(dockerClient.infoCmd()).thenReturn(info);
        Mockito.when(info.exec()).thenReturn(new Info().withNCPU(2));
        try (var backend = newBackend();
                var service = new InstanceServiceImpl(java.time.Clock.systemUTC(), backend, eventBus,
                        store, Mockito.mock(AuthorizationService.class))) {
            service.initialize();
            var caller = new AuthenticatedSession("a-test", "u-test", Session.SubjectType.USER);
            var launch = CreateInstanceRequest.builder().name("too-large").cpu(3).memory(64).containerPort(80).build();
            Assertions.assertThatThrownBy(() -> service.create(caller, launch))
                    .isInstanceOf(ValidationException.class).hasMessage("CPU limit exceeds host capacity");
            Mockito.verify(dockerClient, Mockito.never()).inspectImageCmd(Mockito.anyString());
            Mockito.verify(dockerClient, Mockito.never()).createContainerCmd(Mockito.anyString());
            Mockito.verify(store, Mockito.never()).create(Mockito.any());
        }
    }

    @Test
    void missingImagePullsOnlyRequestedTagAndSanitizesFailure() {
        var backend = newBackend();
        var inspect = Mockito.mock(InspectImageCmd.class);
        var pull = Mockito.mock(PullImageCmd.class);
        Mockito.when(dockerClient.inspectImageCmd("registry:5000/test:one")).thenReturn(inspect);
        Mockito.when(inspect.exec()).thenThrow(new NotFoundException("missing"));
        Mockito.when(dockerClient.pullImageCmd("registry:5000/test")).thenReturn(pull);
        Mockito.when(pull.withTag("one")).thenReturn(pull);
        Mockito.when(pull.exec(Mockito.any(PullImageResultCallback.class)))
                .thenThrow(new IllegalStateException("private registry diagnostic"));

        Assertions.assertThatThrownBy(() -> backend.resolveImage("registry:5000/test:one"))
                .isInstanceOf(jc121f1.services.instance.exceptions.ValidationException.class)
                .hasMessage("Image is unavailable").hasNoCause();
        Mockito.verify(pull).exec(Mockito.any(PullImageResultCallback.class));
    }

    @Test
    void missingPinCannotSilentlyLaunchAMovedTag() {
        var backend = newBackend();
        for (Instance broken : List.of(Instance.builder().image("app:tag").build(),
                Instance.builder().imageExplicit(false).build(),
                Instance.builder().imageDigest("app:tag").build())) {
            Assertions.assertThatThrownBy(() -> backend.create(broken)).isInstanceOf(IllegalStateException.class);
        }
        Mockito.verify(dockerClient, Mockito.never()).createContainerCmd(Mockito.anyString());
    }

    @Test
    void cachedImageUsesItsFullIdWithoutPulling() {
        var backend = newBackend();
        var inspect = Mockito.mock(InspectImageCmd.class);
        var response = Mockito.mock(InspectImageResponse.class);
        Mockito.when(dockerClient.inspectImageCmd("app")).thenReturn(inspect);
        Mockito.when(inspect.exec()).thenReturn(response);
        String pin = "sha256:" + "b".repeat(64);
        Mockito.when(response.getId()).thenReturn(pin);
        Assertions.assertThat(backend.resolveImage("app")).isEqualTo(pin);
        Mockito.verify(dockerClient, Mockito.never()).pullImageCmd(Mockito.anyString());
    }

    @Nested
    class When_creating_an_instance {
        private static final String PIN = "sha256:" + "b".repeat(64);

        @BeforeEach
        void setup() {
            computeBackend = newBackend();
            Mockito.when(instance.imageDigest()).thenReturn(PIN);
            Mockito.when(dockerClient.createContainerCmd(PIN))
                    .thenReturn(createContainerCmd);

            Mockito.when(createContainerCmd.withHostConfig(Mockito.any(HostConfig.class)))
                    .thenReturn(createContainerCmd);

            Mockito.when(createContainerCmd.withName("MiniCloud-" + INSTANCE_ID))
                    .thenReturn(createContainerCmd);

            Mockito.when(createContainerCmd.withLabels(Mockito.any()))
                    .thenReturn(createContainerCmd);

            Mockito.when(createContainerCmd.exec())
                    .thenReturn(createContainerResponse);

            Mockito.when(createContainerResponse.getId())
                    .thenReturn(CONTAINER_ID);
        }

        @Test
        void It_should_create_a_container() {
            computeBackend.create(instance).join();

            Mockito.verify(dockerClient)
                    .createContainerCmd(PIN);

            Mockito.verify(createContainerCmd).exec();
        }

        @Test
        void publishesOnlyTheAssignedLoopbackTcpPort() {
            Mockito.when(instance.containerPort()).thenReturn(8080);
            Mockito.when(instance.assignedHostPort()).thenReturn(49321);
            computeBackend.create(instance).join();
            var config = ArgumentCaptor.forClass(HostConfig.class);
            Mockito.verify(createContainerCmd).withHostConfig(config.capture());
            var ports = config.getValue().getPortBindings().getBindings();
            var target = com.github.dockerjava.api.model.ExposedPort.tcp(8080);
            Mockito.verify(createContainerCmd).withExposedPorts(target);
            Assertions.assertThat(ports).containsOnlyKeys(target);
            Assertions.assertThat(ports.get(target)).hasSize(1);
            Assertions.assertThat(ports.get(target)[0].getHostIp()).isEqualTo("127.0.0.1");
            Assertions.assertThat(ports.get(target)[0].getHostPortSpec()).isEqualTo("49321");
        }

        @Test
        void passesLiteralProcessConfigurationAndLinuxLimits() {
            Mockito.when(instance.command()).thenReturn("/app");
            Mockito.when(instance.args()).thenReturn(List.of("two words", "$literal"));
            Mockito.when(instance.env()).thenReturn(Map.of("MODE", "this=that"));
            computeBackend.create(instance).join();
            Mockito.verify(createContainerCmd).withEntrypoint("/app");
            Mockito.verify(createContainerCmd).withCmd(List.of("two words", "$literal"));
            Mockito.verify(createContainerCmd).withEnv(List.of("MODE=this=that"));
            var config = ArgumentCaptor.forClass(HostConfig.class);
            Mockito.verify(createContainerCmd).withHostConfig(config.capture());
            Assertions.assertThat(config.getValue().getNanoCPUs()).isEqualTo(1_000_000_000L * CPU);
            Assertions.assertThat(config.getValue().getMemory()).isEqualTo((long) MEMORY);
        }

        @Test
        void It_should_create_the_container_with_the_instance_name() {
            computeBackend.create(instance).join();

            Mockito.verify(createContainerCmd)
                    .withName("MiniCloud-" + INSTANCE_ID);
        }

        @Test
        void It_should_complete_successfully() {
            Assertions.assertThat(computeBackend.create(instance).join()).isNull();
        }
    }

    @Nested
    class When_starting_an_instance {

        private CompletableFuture<Event> eventFuture;

        @BeforeEach
        void setup() {
            computeBackend = newBackend();
            Mockito.lenient().when(inspectContainerState.getRunning()).thenReturn(true);

            createContainer();

            eventFuture = CompletableFuture.completedFuture(
                    Mockito.mock(Event.class)
            );

            Mockito.when(eventListener.waitFor(
                    CONTAINER_ID,
                    EventAction.START
            )).thenReturn(eventFuture);

            Mockito.lenient().when(dockerClient.startContainerCmd(CONTAINER_ID))
                    .thenReturn(startContainerCmd);
        }

        @Test
        void It_should_wait_for_a_start_event() {
            computeBackend.start(instance).join();

            Mockito.verify(eventListener)
                    .waitFor(CONTAINER_ID, EventAction.START);
        }

        @Test
        void It_should_start_the_container() {
            computeBackend.start(instance).join();

            Mockito.verify(dockerClient)
                    .startContainerCmd(CONTAINER_ID);

            Mockito.verify(startContainerCmd).exec();
        }

        @Test
        void It_should_complete_when_the_start_event_is_received() {
            Assertions.assertThat(computeBackend.start(instance).join())
                    .isNull();
        }

        @Test
        void It_should_propagate_a_start_failure() {
            RuntimeException exception =
                    new RuntimeException("start failed");

            CompletableFuture<Event> failedFuture =
                    CompletableFuture.failedFuture(exception);

            Mockito.when(eventListener.waitFor(
                    CONTAINER_ID,
                    EventAction.START
            )).thenReturn(failedFuture);
            Mockito.doReturn(false).when(inspectContainerState).getRunning();

            Assertions.assertThatThrownBy(() -> computeBackend.start(instance).join())
                    .isInstanceOf(RuntimeException.class);
            Mockito.verify(dockerClient, Mockito.never()).startContainerCmd(Mockito.anyString());
        }

        @Test
        void lateDockerBindRejectionWinsOverAnEarlierEventTimeout() {
            CompletableFuture<Event> pending = new CompletableFuture<>();
            Mockito.when(eventListener.waitFor(CONTAINER_ID, EventAction.START)).thenReturn(pending);
            Mockito.doReturn(false).when(inspectContainerState).getRunning();
            Mockito.doAnswer(call -> {
                pending.completeExceptionally(new java.util.concurrent.TimeoutException());
                throw new InternalServerErrorException("bind: address already in use");
            }).when(startContainerCmd).exec();
            Assertions.assertThatThrownBy(() -> computeBackend.start(instance).join())
                    .hasRootCauseInstanceOf(PortAllocator.BindConflict.class);
        }

        @Test
        void It_should_fail_the_wait_when_the_start_command_fails() {
            CompletableFuture<Event> pending = new CompletableFuture<>();
            Mockito.when(eventListener.waitFor(CONTAINER_ID, EventAction.START)).thenReturn(pending);
            Mockito.doReturn(false).when(inspectContainerState).getRunning();
            Mockito.doThrow(new IllegalStateException("start failed")).when(startContainerCmd).exec();
            Assertions.assertThatThrownBy(() -> computeBackend.start(instance).join())
                    .hasRootCauseMessage("start failed");
            Assertions.assertThat(pending).isCompletedExceptionally();
        }
    }

    @Nested
    class When_stopping_an_instance {

        private CompletableFuture<Event> eventFuture;

        @BeforeEach
        void setup() {
            computeBackend = newBackend();
            Mockito.lenient().when(inspectContainerState.getRunning()).thenReturn(false);

            createContainer();

            eventFuture = CompletableFuture.completedFuture(
                    Mockito.mock(Event.class)
            );

            Mockito.when(eventListener.waitFor(
                    CONTAINER_ID,
                    EventAction.DIE
            )).thenReturn(eventFuture);

            Mockito.lenient().when(dockerClient.stopContainerCmd(CONTAINER_ID))
                    .thenReturn(stopContainerCmd);
        }

        @Test
        void It_should_wait_for_a_die_event() {
            computeBackend.stop(instance).join();

            Mockito.verify(eventListener)
                    .waitFor(CONTAINER_ID, EventAction.DIE);
        }

        @Test
        void It_should_stop_the_container() {
            computeBackend.stop(instance).join();

            Mockito.verify(dockerClient)
                    .stopContainerCmd(CONTAINER_ID);

            Mockito.verify(stopContainerCmd).exec();
        }

        @Test
        void It_should_complete_when_the_die_event_is_received() {
            Assertions.assertThat(computeBackend.stop(instance).join())
                    .isNull();
        }

        @Test
        void It_should_propagate_a_stop_failure() {
            RuntimeException exception =
                    new RuntimeException("stop failed");

            CompletableFuture<Event> failedFuture =
                    CompletableFuture.failedFuture(exception);

            Mockito.when(eventListener.waitFor(
                    CONTAINER_ID,
                    EventAction.DIE
            )).thenReturn(failedFuture);
            Mockito.doReturn(true).when(inspectContainerState).getRunning();

            Assertions.assertThatThrownBy(() -> computeBackend.stop(instance).join());
            Mockito.verify(dockerClient, Mockito.never()).stopContainerCmd(Mockito.anyString());
        }

        @Test
        void It_should_fail_the_wait_when_the_stop_command_fails() {
            CompletableFuture<Event> pending = new CompletableFuture<>();
            Mockito.when(eventListener.waitFor(CONTAINER_ID, EventAction.DIE)).thenReturn(pending);
            Mockito.doReturn(true).when(inspectContainerState).getRunning();
            Mockito.doThrow(new IllegalStateException("stop failed")).when(stopContainerCmd).exec();
            Assertions.assertThatThrownBy(() -> computeBackend.stop(instance).join())
                    .hasRootCauseMessage("stop failed");
            Assertions.assertThat(pending).isCompletedExceptionally();
        }
    }

    @Nested
    class When_deleting_an_instance {

        @BeforeEach
        void setup() {
            computeBackend = newBackend();

            createContainer();

            Mockito.when(dockerClient.removeContainerCmd(CONTAINER_ID))
                    .thenReturn(removeContainerCmd);

            Mockito.when(removeContainerCmd.withForce(true))
                    .thenReturn(removeContainerCmd);

            Mockito.when(instance.id()).thenReturn(INSTANCE_ID);
        }

        @Test
        void It_should_remove_the_container() {
            computeBackend.delete(instance).join();

            Mockito.verify(dockerClient)
                    .removeContainerCmd(CONTAINER_ID);

            Mockito.verify(removeContainerCmd).exec();
        }

        @Test
        void It_should_allow_repeated_deletion() {
            computeBackend.delete(instance).join();
            computeBackend.delete(instance).join();
            Mockito.verify(removeContainerCmd).exec();
        }

        @Test
        void It_should_treat_an_already_removed_container_as_deleted() {
            Mockito.doThrow(new NotFoundException("already absent")).when(removeContainerCmd).exec();
            computeBackend.delete(instance).join();
            computeBackend.delete(instance).join();
            Mockito.verify(removeContainerCmd).exec();
            Assertions.assertThat(computeBackend.describeStatuses(List.of(instance)))
                    .containsEntry(INSTANCE_ID, ComputeStatus.MISSING);
        }

        @Test
        void It_should_preserve_mapping_when_deletion_fails() {
            Mockito.doThrow(new IllegalStateException("daemon failed")).when(removeContainerCmd).exec();
            Assertions.assertThatThrownBy(() -> computeBackend.delete(instance).join())
                    .hasRootCauseMessage("daemon failed");
            Assertions.assertThat(computeBackend.describeStatuses(List.of(instance)))
                    .containsEntry(INSTANCE_ID, ComputeStatus.RUNNING);
        }

        @Test
        void It_should_remove_mapping_even_when_a_die_event_updates_it_during_deletion() {
            Consumer<DockerContainerEvent> consumer = dockerEventConsumer();
            Mockito.doAnswer(invocation -> {
                consumer.accept(new DockerContainerEvent(CONTAINER_ID, EventAction.DIE));
                return null;
            }).when(removeContainerCmd).exec();
            computeBackend.delete(instance).join();
            Assertions.assertThat(computeBackend.describeStatuses(List.of(instance)))
                    .containsEntry(INSTANCE_ID, ComputeStatus.MISSING);
        }

        @Test
        void It_should_complete_successfully() {
            Assertions.assertThat(computeBackend.delete(instance).join())
                    .isNull();
        }

        @Test
        void It_should_no_longer_have_a_container_for_the_instance() {
            computeBackend.delete(instance).join();

            Assertions.assertThatThrownBy(
                    () -> computeBackend.start(instance).join()
            ).hasMessageContaining("No Docker container exists");
        }
    }

    @Nested
    class When_an_instance_has_no_container {

        @BeforeEach void setup() {
            computeBackend = newBackend();

            Mockito.when(instance.id()).thenReturn(INSTANCE_ID);
        }

        @Test
        void Start_should_throw() {
            Assertions.assertThatThrownBy(
                    () -> computeBackend.start(instance).join()
            ).hasMessageContaining("No Docker container exists");
        }

        @Test
        void Stop_should_throw() {
            Assertions.assertThatThrownBy(
                    () -> computeBackend.stop(instance).join()
            ).hasMessageContaining("No Docker container exists");
        }

        @Test
        void Delete_should_succeed_when_already_absent() {
            Assertions.assertThat(computeBackend.delete(instance).join()).isNull();
            Mockito.verify(dockerClient, Mockito.never()).removeContainerCmd(Mockito.anyString());
        }
    }

    @Nested
    class When_closing {

        @BeforeEach
        void setup() {
            computeBackend = newBackend();

            createContainer();
        }

        @Test
        void It_should_close_the_event_listener() throws Exception {
            computeBackend.close();

            Mockito.verify(eventListener).close();
        }

        @Test
        void It_should_preserve_the_container() throws Exception {
            computeBackend.close();

            Mockito.verify(dockerClient, Mockito.never()).stopContainerCmd(Mockito.anyString());
            Mockito.verify(dockerClient, Mockito.never()).removeContainerCmd(Mockito.anyString());
        }

        @Test
        void It_should_close_the_docker_client() throws Exception {
            computeBackend.close();

            Mockito.verify(dockerClient).close();
        }

        @Test
        void It_should_unsubscribe_the_original_event_consumer() throws Exception {
            Consumer<DockerContainerEvent> consumer = dockerEventConsumer();
            computeBackend.close();
            Mockito.verify(eventBus).unsubscribe(DockerContainerEvent.class, consumer);
            consumer.accept(new DockerContainerEvent(CONTAINER_ID, EventAction.UNHEALTHY));
            Mockito.verify(eventBus, Mockito.never()).publish(Mockito.any());
        }

        @Test
        void It_should_close_resources_only_once() throws Exception {
            computeBackend.close();
            computeBackend.close();
            Mockito.verify(eventListener).close();
            Mockito.verify(dockerClient).close();
        }

        @Test
        void It_should_still_close_the_client_when_the_listener_fails() throws Exception {
            IOException failure = new IOException("listener close failed");
            Mockito.doThrow(failure).when(eventListener).close();
            Assertions.assertThatThrownBy(computeBackend::close).isSameAs(failure);
            Mockito.verify(dockerClient).close();
        }

        @Test
        void It_should_preserve_both_close_failures() throws Exception {
            IOException listenerFailure = new IOException("listener close failed");
            IOException clientFailure = new IOException("client close failed");
            Mockito.doThrow(listenerFailure).when(eventListener).close();
            Mockito.doThrow(clientFailure).when(dockerClient).close();
            Assertions.assertThatThrownBy(computeBackend::close)
                    .isSameAs(listenerFailure)
                    .hasSuppressedException(clientFailure);
        }

        @Test
        void It_should_reject_operations_after_close() throws Exception {
            computeBackend.close();
            Mockito.clearInvocations(dockerClient, eventListener);
            Assertions.assertThatThrownBy(() -> computeBackend.create(instance))
                    .isInstanceOf(IllegalStateException.class);
            Assertions.assertThatThrownBy(() -> computeBackend.start(instance))
                    .isInstanceOf(IllegalStateException.class);
            Assertions.assertThatThrownBy(() -> computeBackend.stop(instance))
                    .isInstanceOf(IllegalStateException.class);
            Assertions.assertThatThrownBy(() -> computeBackend.delete(instance))
                    .isInstanceOf(IllegalStateException.class);
            Assertions.assertThatThrownBy(() -> computeBackend.describeStatuses(List.of(instance)))
                    .isInstanceOf(IllegalStateException.class);
            Mockito.verifyNoInteractions(dockerClient, eventListener);
        }
    }

    @Nested
    class When_reconciling_containers {

        @Test
        void It_should_discover_a_running_container() {
            Container container = createDockerContainer(
                    INSTANCE_ID,
                    CONTAINER_ID,
                    "running"
            );

            Mockito.when(listContainersCmd.exec())
                    .thenReturn(List.of(container));

            DockerComputeBackend backend = newBackend();
            Mockito.lenient().when(inspectContainerState.getRunning()).thenReturn(true);

            Assertions.assertThat(
                    backend.describeStatuses(List.of(instance))
            ).containsEntry(
                    INSTANCE_ID,
                    ComputeStatus.RUNNING
            );
        }

        @Test
        void It_should_discover_a_stopped_container() {
            Container container = createDockerContainer(
                    INSTANCE_ID,
                    CONTAINER_ID,
                    "exited"
            );

            Mockito.when(listContainersCmd.exec())
                    .thenReturn(List.of(container));

            DockerComputeBackend backend = newBackend();

            Assertions.assertThat(
                    backend.describeStatuses(List.of(instance))
            ).containsEntry(
                    INSTANCE_ID,
                    ComputeStatus.STOPPED
            );
        }

        @Test
        void It_should_include_stopped_containers_in_discovery() {
            Container container = createDockerContainer(
                    INSTANCE_ID,
                    CONTAINER_ID,
                    "exited"
            );

            Mockito.when(listContainersCmd.exec())
                    .thenReturn(List.of(container));

            newBackend();

            Mockito.verify(listContainersCmd)
                    .withShowAll(true);
        }

        @Test
        void It_should_ignore_containers_without_an_instance_label() {
            Container container = Mockito.mock(Container.class);

            Mockito.when(container.getLabels())
                    .thenReturn(Map.of());

            Mockito.when(listContainersCmd.exec())
                    .thenReturn(List.of(container));

            DockerComputeBackend backend = newBackend();

            Assertions.assertThat(
                    backend.describeStatuses(List.of(instance))
            ).containsEntry(
                    INSTANCE_ID,
                    ComputeStatus.MISSING
            );
        }

        @Test
        void It_should_ignore_containers_for_other_instances() {
            Container container = createDockerContainer(
                    "i-other",
                    "other-container",
                    "running"
            );

            Mockito.when(listContainersCmd.exec())
                    .thenReturn(List.of(container));

            DockerComputeBackend backend = newBackend();

            Assertions.assertThat(
                    backend.describeStatuses(List.of(instance))
            ).containsEntry(
                    INSTANCE_ID,
                    ComputeStatus.MISSING
            );
        }

        @Test
        void It_should_discover_multiple_containers() {
            String secondInstanceId = "i-456";

            Instance secondInstance = Mockito.mock(Instance.class);
            Mockito.when(secondInstance.id())
                    .thenReturn(secondInstanceId);

            Container runningContainer = createDockerContainer(
                    INSTANCE_ID,
                    CONTAINER_ID,
                    "running"
            );

            Container stoppedContainer = createDockerContainer(
                    secondInstanceId,
                    "container-456",
                    "exited"
            );

            Mockito.when(listContainersCmd.exec())
                    .thenReturn(List.of(
                            runningContainer,
                            stoppedContainer
                    ));

            DockerComputeBackend backend = newBackend();

            Assertions.assertThat(
                    backend.describeStatuses(
                            List.of(instance, secondInstance)
                    )
            ).containsExactlyInAnyOrderEntriesOf(
                    Map.of(
                            INSTANCE_ID,
                            ComputeStatus.RUNNING,
                            secondInstanceId,
                            ComputeStatus.STOPPED
                    )
            );
        }

        @Test
        void It_should_restore_the_container_mapping() {
            Container container = createDockerContainer(
                    INSTANCE_ID,
                    CONTAINER_ID,
                    "running"
            );

            Mockito.when(listContainersCmd.exec())
                    .thenReturn(List.of(container));

            String pin = "sha256:" + "a".repeat(64);
            Mockito.when(instance.imageDigest()).thenReturn(pin);
            Mockito.when(container.getImageId()).thenReturn(pin);
            DockerComputeBackend backend = newBackend();
            Mockito.doReturn(true).when(inspectContainerState).getRunning();

            Mockito.when(dockerClient.startContainerCmd(CONTAINER_ID))
                    .thenReturn(startContainerCmd);

            Mockito.when(eventListener.waitFor(
                    CONTAINER_ID,
                    EventAction.START
            )).thenReturn(
                    CompletableFuture.completedFuture(
                            Mockito.mock(Event.class)
                    )
            );

            backend.start(instance).join();

            Mockito.verify(dockerClient)
                    .startContainerCmd(CONTAINER_ID);

            Mockito.verify(startContainerCmd)
                    .exec();
        }

        @Test
        void It_should_report_an_unknown_instance_as_missing() {
            Mockito.when(listContainersCmd.exec())
                    .thenReturn(List.of());

            DockerComputeBackend backend = newBackend();

            Assertions.assertThat(
                    backend.describeStatuses(List.of(instance))
            ).containsEntry(
                    INSTANCE_ID,
                    ComputeStatus.MISSING
            );
        }
    }

    @Nested
    class When_receiving_a_docker_lifecycle_event {

        @BeforeEach
        void setup() {
            computeBackend = newBackend();
            createContainer();
        }

        @Test
        void It_should_update_status_for_start_and_die_events() {
            Consumer<DockerContainerEvent> consumer = dockerEventConsumer();
            Mockito.doReturn(false).when(inspectContainerState).getRunning();

            consumer.accept(new DockerContainerEvent(CONTAINER_ID, EventAction.DIE));
            Awaitility.await().untilAsserted(() -> Assertions.assertThat(computeBackend.describeStatuses(List.of(instance)))
                    .containsEntry(INSTANCE_ID, ComputeStatus.STOPPED));

            Mockito.doReturn(true).when(inspectContainerState).getRunning();
            consumer.accept(new DockerContainerEvent(CONTAINER_ID, EventAction.START));

            Awaitility.await().untilAsserted(() -> Assertions.assertThat(computeBackend.describeStatuses(List.of(instance)))
                    .containsEntry(INSTANCE_ID, ComputeStatus.RUNNING));
        }

        @Test
        void It_should_publish_an_instance_health_event() {
            HealthState health = Mockito.mock(HealthState.class);
            Mockito.when(health.getStatus()).thenReturn("unhealthy");
            Mockito.when(inspectContainerState.getHealth()).thenReturn(health);
            Mockito.when(inspectContainerState.getRunning()).thenReturn(true);
            dockerEventConsumer().accept(new DockerContainerEvent(
                    CONTAINER_ID,
                    EventAction.UNHEALTHY
            ));

            Awaitility.await().untilAsserted(() -> Mockito.verify(eventBus).publish(new InstanceHealthEvent(
                    INSTANCE_ID, EventAction.UNHEALTHY)));
            Assertions.assertThat(computeBackend.describeStatuses(List.of(instance)))
                    .containsEntry(INSTANCE_ID, ComputeStatus.RUNNING);
        }

        @Test
        void It_should_not_publish_health_events_for_unknown_containers() {
            dockerEventConsumer().accept(new DockerContainerEvent(
                    "unknown-container",
                    EventAction.HEALTHY
            ));

            Mockito.verify(eventBus, Mockito.never()).publish(Mockito.any());
        }
    }

    private DockerComputeBackend newBackend() {
        DockerComputeBackend backend = new DockerComputeBackend(
                dockerClient,
                eventListener,
                eventBus,
                executor
        );
        backend.initialize();
        return backend;
    }

    @SuppressWarnings("unchecked")
    private Consumer<DockerContainerEvent> dockerEventConsumer() {
        ArgumentCaptor<Consumer<DockerContainerEvent>> captor =
                ArgumentCaptor.forClass(Consumer.class);

        Mockito.verify(eventBus, Mockito.atLeastOnce()).subscribe(
                Mockito.eq(DockerContainerEvent.class),
                captor.capture()
        );

        return captor.getValue();
    }

    private Container createDockerContainer(
            String instanceId,
            String containerId,
            String state) {

        Container container = Mockito.mock(Container.class);

        Mockito.when(container.getId())
                .thenReturn(containerId);

        Mockito.when(container.getNames())
                .thenReturn(new String[]{
                        "MiniCloud-" + instanceId
                });

        Mockito.when(container.getLabels())
                .thenReturn(Map.of(
                        INSTANCE_LABEL_KEY,
                        instanceId
                ));

        Mockito.when(container.getState())
                .thenReturn(state);

        return container;
    }

    private void createContainer() {
        Mockito.when(instance.image()).thenReturn(Instance.LEGACY_IMAGE);
        Mockito.when(instance.imageExplicit()).thenReturn(null);
        Mockito.when(dockerClient.createContainerCmd("jc121f1/alpine"))
                .thenReturn(createContainerCmd);

        Mockito.when(createContainerCmd.withHostConfig(Mockito.any(HostConfig.class)))
                .thenReturn(createContainerCmd);

        Mockito.when(createContainerCmd.withName("MiniCloud-" + INSTANCE_ID))
                .thenReturn(createContainerCmd);

        Mockito.when(createContainerCmd.exec())
                .thenReturn(createContainerResponse);

        Mockito.when(createContainerCmd.withLabels(Mockito.any()))
                .thenReturn(createContainerCmd);

        Mockito.when(createContainerResponse.getId())
                .thenReturn(CONTAINER_ID);

        computeBackend.create(instance).join();
    }
}
