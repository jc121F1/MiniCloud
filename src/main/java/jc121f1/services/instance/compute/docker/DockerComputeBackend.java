package jc121f1.services.instance.compute.docker;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.PullImageResultCallback;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.Event;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.exception.DockerException;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.Ports;
import com.google.common.annotations.VisibleForTesting;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jc121f1.model.instance.dao.DockerContainer;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.DiagnosticsReader;
import jc121f1.services.instance.compute.ImageResolver;
import jc121f1.services.instance.compute.PortAllocator;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.compute.ComputeOutcomeException;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.InstanceDiagnostics;
import jc121f1.model.instance.InstanceDiagnostics.Outcome;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.ReadinessReason;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.events.InstanceHealthEvent;

import jc121f1.common.validation.FieldViolation;
import jc121f1.services.instance.exceptions.ValidationException;

import javax.inject.Inject;
import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class DockerComputeBackend implements ComputeBackend, ImageResolver, PortAllocator,
        DiagnosticsReader {

    @VisibleForTesting
    public static final String INSTANCE_LABEL_KEY = "minicloud.instance-id";

    private static final int LOG_TIMEOUT_SECONDS = 5;

    private final Map<String, DockerContainer> instanceToContainer =
            new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> observationRevisions = new ConcurrentHashMap<>();

    @SuppressFBWarnings(
            value = "EI_EXPOSE_REP2",
            justification = "dockerClient is an injected service dependency and is intentionally shared."
    )
    private final DockerClient dockerClient;

    private final EventBus eventBus;

    private final DockerEventListener eventListener;

    private final Executor computeExecutor;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Consumer<DockerContainerEvent> eventConsumer = this::handleDockerEvent;
    private volatile boolean initialized;

    @Inject
    public DockerComputeBackend(
            DockerClient dockerClient,
            DockerEventListener eventListener,
            EventBus eventBus,
            Executor executor
    ) {
        this.dockerClient = dockerClient;
        this.eventListener = eventListener;
        this.eventBus = eventBus;
        this.computeExecutor = executor;
    }

    @Override
    public synchronized void initialize() {
        if (closed.get()) {
            throw new IllegalStateException("Docker backend is closed");
        }
        if (initialized) {
            return;
        }
        try {
            eventListener.initialize();
            reconcileContainers().join();
            eventBus.subscribe(DockerContainerEvent.class, eventConsumer);
            initialized = true;
        } catch (RuntimeException | Error failure) {
            try {
                close();
            } catch (Exception cleanupFailure) {
                if (cleanupFailure != failure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }
    }

    public void validateLimits(int cpu, int memoryMiB) {
        requireOpen();
        if (memoryMiB < 6) {
            throw new ValidationException("Docker needs at least 6 MiB", List.of(new FieldViolation("memory", "too_small")));
        }
        Integer available = dockerClient.infoCmd().exec().getNCPU();
        if (available == null || available <= 0) {
            throw new IllegalStateException("Docker did not report CPU capacity");
        }
        if (cpu > available) {
            throw new ValidationException("CPU limit exceeds host capacity", List.of(new FieldViolation("cpu", "too_large")));
        }
    }

    @Override
    public int selectHostPort(Integer requested) {
        requireOpen();
        // Probe without accepting connections. Docker remains authoritative if a competing bind wins later.
        try (ServerSocket probe = new ServerSocket()) {
            // Permit immediate reuse after a prior connection reaches TIME_WAIT, never share a listener.
            probe.setReuseAddress(true);
            probe.bind(new InetSocketAddress("127.0.0.1", requested == null ? 0 : requested));
            return probe.getLocalPort();
        } catch (BindException busy) {
            throw new ConflictException("Host port is already in use");
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to check host port", failure);
        }
    }

    public jc121f1.services.volume.DockerImages customImages() {
        return new jc121f1.services.volume.DockerImages(dockerClient);
    }

    private String ordinaryImage(String reference) {
        var result = dockerClient.inspectImageCmd(reference).exec();
        var config = result.getConfig();
        var labels = config == null ? null : config.getLabels();
        if (labels != null && labels.containsKey(jc121f1.services.volume.DockerImages.IMAGE_LABEL)) {
            throw new ConflictException("Captured images require an authorized local reference");
        }
        return result.getId();
    }

    @Override
    public String resolveImage(String reference) {
        requireOpen();
        try {
            String id;
            try {
                id = ordinaryImage(reference);
            } catch (NotFoundException missing) {
                pullImage(reference);
                id = ordinaryImage(reference);
            }
            if (id != null && id.matches("sha256:[0-9a-f]{64}")) {
                return id;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | IOException failure) {
            // Do not propagate Docker/registry diagnostics into the HTTP response.
        }
        throw new ValidationException("Image is unavailable", List.of(new FieldViolation("image", "unavailable")));
    }

    private void pullImage(String reference) throws IOException, InterruptedException {
        // A missing tag in the daemon pull API fetches *all* tags. Account for registry ports too.
        int separator = reference.indexOf('@');
        if (separator < 0) {
            separator = reference.lastIndexOf(':');
        }
        boolean tagged = separator > reference.lastIndexOf('/');
        String repository = tagged ? reference.substring(0, separator) : reference;
        String tag = tagged ? reference.substring(separator + 1) : "latest";
        try (var callback = new PullImageResultCallback()) {
            dockerClient.pullImageCmd(repository).withTag(tag).exec(callback);
            if (!callback.awaitCompletion(60, TimeUnit.SECONDS)) {
                throw new IOException("Image pull timed out");
            }
        }
    }

    @Override
    public CompletableFuture<Void> create(Instance instance) {
        requireOpen();
        String pin = instance.imageDigest();
        if (pin == null && (!Instance.LEGACY_IMAGE.equals(instance.image()) || instance.imageExplicit() != null)) {
            throw new IllegalStateException("Missing image pin");
        }
        if (pin != null && !pin.matches("sha256:[0-9a-f]{64}")) {
            throw new IllegalStateException("Invalid image pin");
        }
        String containerName = "MiniCloud-" + instance.id();
        return CompletableFuture.runAsync(() -> {
            HostConfig host = HostConfig.newHostConfig()
                    .withNanoCPUs(1_000_000_000L * instance.cpu())
                    .withMemory(instance.memoryInBytes());
            Map<String, String> labels = new HashMap<>();
            labels.put(INSTANCE_LABEL_KEY, instance.id());
            instance.tags().forEach((key, value) -> labels.put("minicloud.tag." + key, value));
            CreateContainerCmd createCommand = dockerClient
                    .createContainerCmd(pin == null ? Instance.LEGACY_IMAGE : pin)
                    .withHostConfig(host)
                    .withName(containerName)
                    .withLabels(labels);

            if (instance.containerPort() != null) {
                ExposedPort target = ExposedPort.tcp(instance.containerPort());
                int published = instance.assignedHostPort();
                if (published < 1024 || published > 65535) {
                    throw new IllegalStateException("Invalid host port allocation");
                }
                host.withPortBindings(new Ports(target, Ports.Binding.bindIpAndPort("127.0.0.1", published)));
                createCommand.withExposedPorts(target);
            }
            if (instance.command() != null) {
                createCommand.withEntrypoint(instance.command());
            }
            if (!instance.args().isEmpty()) {
                createCommand.withCmd(instance.args());
            }
            if (instance.volumeId() != null) {
                host.withBinds(new jc121f1.services.volume.DockerVolumes(dockerClient)
                        .mount(instance.volumeId(), instance.mountPath()));
            }
            if (instance.networkId() != null) {
                host.withNetworkMode(new jc121f1.services.network.PrivateNetworks(dockerClient)
                        .ensureBridge(instance.networkId(), instance.id()));
            }
            if (!instance.env().isEmpty() || instance.launchPublicKey() != null) {
                var environment = new java.util.HashMap<>(instance.env());
                if (instance.launchPublicKey() != null) {
                    environment.put("MINICLOUD_PUBLIC_KEY", instance.launchPublicKey());
                }
                createCommand.withEnv(environment.entrySet().stream()
                        .map(entry -> entry.getKey() + "=" + entry.getValue()).toList());
            }

            CreateContainerResponse response = createCommand.exec();

            instanceToContainer.put(
                    instance.id(),
                    DockerContainer.builder()
                            .instanceId(instance.id())
                            .id(response.getId())
                            .imageId(pin)
                            .name(containerName)
                            .status(ComputeStatus.RUNNING).build()
            );
        }, computeExecutor);
    }

    @Override
    public CompletableFuture<Void> start(Instance instance) {
        requireOpen();
        String containerId = getContainerId(instance);
        if (instance.containerPort() == null) {
            return startContainer(containerId);
        }
        // A rejected Docker bind can detach the stopped container's network. Check its actual
        // state first so a running container's own listener is never mistaken for a conflict.
        return observeContainerStatus(containerId, true, null).handle((status, failure) -> {
            if (failure != null) {
                throw new ComputeOutcomeException("Cannot inspect published container", null, failure);
            }
            return status;
        }).thenCompose(status -> {
            if (status == ComputeStatus.RUNNING) {
                return verifyPublication(instance, containerId, false);
            }
            if (status != ComputeStatus.STOPPED) {
                throw new ComputeOutcomeException("Cannot start published container", status, null);
            }
            Integer assigned = instance.assignedHostPort();
            if (assigned == null || assigned < 1024 || assigned > 65535) {
                throw new ComputeOutcomeException("Invalid stored port allocation", status, null);
            }
            try {
                selectHostPort(assigned);
            } catch (ConflictException busy) {
                throw new PortAllocator.BindConflict();
            }
            AtomicBoolean startedHere = new AtomicBoolean();
            return commandAwaitingEvent(containerId, EventAction.START, ComputeStatus.RUNNING, () -> {
                dockerClient.startContainerCmd(containerId).exec();
                startedHere.set(true);
            }).thenCompose(ignored -> verifyPublication(instance, containerId, startedHere.get()));
        });
    }

    /** Recovery must verify a running workload without issuing another start or stopping it. */
    public CompletableFuture<Void> verifyPublication(Instance instance) {
        requireOpen();
        return verifyPublication(instance, getContainerId(instance), false);
    }

    private CompletableFuture<Void> verifyPublication(Instance instance, String containerId, boolean startedHere) {
        return CompletableFuture.supplyAsync(() -> {
            requireOpen();
            InspectContainerResponse inspection = dockerClient.inspectContainerCmd(containerId).exec();
            if (!Boolean.TRUE.equals(inspection.getState().getRunning()) || inspection.getNetworkSettings() == null) {
                throw new IllegalStateException("Cannot confirm live network settings");
            }
            return matchesPublication(instance, inspection.getNetworkSettings().getPorts());
        }, computeExecutor).handle((matches, failure) -> {
            if (failure != null) {
                throw new ComputeOutcomeException("Cannot verify published port", null, failure);
            }
            return matches;
        }).thenCompose(matches -> {
            if (matches) {
                return CompletableFuture.completedFuture(null);
            }
            if (!containerId.equals(getContainerId(instance))) {
                throw new ComputeOutcomeException("Container changed during publication check", null, null);
            }
            if (!startedHere) {
                throw new PortAllocator.PublicationMismatch();
            }
            // Only undo a successful start issued by this operation, using the same immutable ID.
            requireOpen();
            return commandAwaitingEvent(containerId, EventAction.DIE, ComputeStatus.STOPPED,
                    () -> dockerClient.stopContainerCmd(containerId).exec()).handle((ignored, failure) -> {
                        if (failure != null) {
                            throw new ComputeOutcomeException("Cannot confirm rollback of published start", null, failure);
                        }
                        throw new PortAllocator.BindConflict();
                    });
        });
    }

    /** While a list is assembled an event may supersede even an already completed inspection. */
    public BooleanSupplier readinessGuard(String instanceId) {
        DockerContainer captured = instanceToContainer.get(instanceId);
        if (captured == null || captured.getStatus() != ComputeStatus.RUNNING) {
            return () -> false;
        }
        AtomicLong generation = observationRevisions.computeIfAbsent(captured.getId(), ignored -> new AtomicLong());
        long revision = generation.get();
        return () -> !closed.get() && generation.get() == revision && instanceToContainer.get(instanceId) == captured;
    }

    /** For legacy health-induced MISSING rows, only after unambiguous inventory ownership checks. */
    public boolean canRecoverMissing(Instance instance) {
        String owner = instance.accountId();
        if (instance.state() != InstanceState.MISSING || owner == null || owner.isBlank()
                || Boolean.TRUE.equals(instance.stopRequested())) {
            return false;
        }
        BooleanSupplier current = readinessGuard(instance.id());
        return inspectReadiness(instance) == ReadinessReason.HEALTHY && current.getAsBoolean();
    }

    /** Read-only inspection, independent of the lifecycle event stream and its status cache. */
    public ReadinessReason inspectReadiness(Instance instance) {
        requireOpen();
        DockerContainer mapped = instanceToContainer.get(instance.id());
        if (mapped == null) {
            return ReadinessReason.FAILED;
        }
        if (mapped.checkedFor(instance).getStatus() == ComputeStatus.IMAGE_MISMATCH) {
            return ReadinessReason.IMAGE_MISMATCH;
        }
        InspectContainerResponse response;
        try {
            response = dockerClient.inspectContainerCmd(mapped.getId()).exec();
        } catch (NotFoundException absent) {
            return ReadinessReason.FAILED;
        }
        if (mapped != instanceToContainer.get(instance.id()) || closed.get()) {
            return ReadinessReason.OBSERVATION_UNAVAILABLE;
        }
        if (instance.imageDigest() != null && !instance.imageDigest().equals(response.getImageId())) {
            return ReadinessReason.IMAGE_MISMATCH;
        }
        if (instance.state() == InstanceState.MISSING) {
            var config = response.getConfig();
            if (config == null) {
                return ReadinessReason.OBSERVATION_UNAVAILABLE;
            }
            var labels = config.getLabels();
            if (labels == null || !instance.id().equals(labels.get(INSTANCE_LABEL_KEY))
                    || !("/MiniCloud-" + instance.id()).equals(response.getName())
                    || !mapped.getId().equals(response.getId())) {
                return ReadinessReason.OBSERVATION_UNAVAILABLE;
            }
            if (instance.imageDigest() == null && (instance.imageExplicit() != null
                    || !Instance.LEGACY_IMAGE.equals(instance.image()) || !Instance.LEGACY_IMAGE.equals(config.getImage()))) {
                return ReadinessReason.IMAGE_MISMATCH;
            }
        }
        var state = response.getState();
        if (state == null) {
            return ReadinessReason.OBSERVATION_UNAVAILABLE;
        }
        Boolean running = state.getRunning();
        if (running == null) {
            return ReadinessReason.OBSERVATION_UNAVAILABLE;
        }
        if (!running) {
            return instance.state() == InstanceState.STOPPED && Long.valueOf(0L).equals(state.getExitCodeLong())
                    ? ReadinessReason.STOPPED : ReadinessReason.FAILED;
        }
        if ((instance.state() != InstanceState.RUNNING && instance.state() != InstanceState.MISSING)
                || Boolean.TRUE.equals(state.getPaused())
                || Boolean.TRUE.equals(state.getRestarting()) || Boolean.TRUE.equals(state.getDead())) {
            return ReadinessReason.FAILED;
        }
        var network = response.getNetworkSettings();
        if (instance.containerPort() != null && (network == null || !matchesPublication(instance, network.getPorts()))) {
            return ReadinessReason.PORT_MISMATCH;
        }
        var health = state.getHealth();
        if (health == null) {
            return ReadinessReason.NO_HEALTH_CHECK;
        }
        Integer failures = health.getFailingStreak();
        if (failures != null && failures > 0) {
            return ReadinessReason.UNHEALTHY;
        }
        return switch (health.getStatus()) {
            case "healthy" -> ReadinessReason.HEALTHY;
            case "starting" -> ReadinessReason.STARTING;
            case "unhealthy" -> ReadinessReason.UNHEALTHY;
            case null, default -> ReadinessReason.OBSERVATION_UNAVAILABLE;
        };
    }

    @Override
    public InstanceDiagnostics readDiagnostics(Instance instance, int tail, Instant since) {
        requireOpen();
        DockerContainer mapped = instanceToContainer.get(instance.id());
        if (mapped == null) {
            return InstanceDiagnostics.withoutLogs(instance.id(), Outcome.NO_CONTAINER, null);
        }
        InspectContainerResponse response;
        try {
            response = dockerClient.inspectContainerCmd(mapped.getId()).exec();
        } catch (NotFoundException absent) {
            return InstanceDiagnostics.withoutLogs(instance.id(), Outcome.NO_CONTAINER, null);
        }
        if (mapped.checkedFor(instance).getStatus() == ComputeStatus.IMAGE_MISMATCH
                || (instance.imageDigest() != null && !instance.imageDigest().equals(response.getImageId()))) {
            return InstanceDiagnostics.withoutLogs(instance.id(), Outcome.IMAGE_MISMATCH, null);
        }
        var state = response.getState();
        Long exit = state.getExitCodeLong();
        Outcome outcome = processOutcome(state, exit);
        Integer exitCode = outcome == Outcome.RUNNING || outcome == Outcome.NOT_STARTED || exit == null
                ? null : Integer.valueOf(exit.intValue());
        try (DockerLogCollector logs = new DockerLogCollector(tail, since)) {
            // One extra record shows whether older output was left out.
            var command = dockerClient.logContainerCmd(mapped.getId()).withStdOut(true).withStdErr(true)
                    .withTimestamps(true).withFollowStream(false).withTail(tail + 1);
            if (since != null) {
                command.withSince(Math.toIntExact(since.getEpochSecond()));
            }
            command.exec(logs);
            if (logs.awaitCompletion(LOG_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                return InstanceDiagnostics.withLogs(instance.id(), outcome, exitCode, logs.truncated(), logs.entries());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | IOException unavailable) {
            // The logging driver may not support reads. Do not expose Docker's explanation.
        }
        return InstanceDiagnostics.withoutLogs(instance.id(), outcome, exitCode);
    }

    private static Outcome processOutcome(InspectContainerResponse.ContainerState state, Long exit) {
        if (Boolean.TRUE.equals(state.getRunning())) {
            return Outcome.RUNNING;
        }
        boolean failed = exit != null && exit != 0;
        String startedAt = state.getStartedAt();
        if (startedAt == null || startedAt.startsWith("0001-")) {
            return failed ? Outcome.START_FAILED : Outcome.NOT_STARTED;
        }
        return Boolean.TRUE.equals(state.getOOMKilled()) ? Outcome.OUT_OF_MEMORY : Outcome.EXITED;
    }

    private static boolean matchesPublication(Instance instance, Ports ports) {
        if (ports == null || ports.getBindings() == null || instance.assignedHostPort() == null) {
            return false;
        }
        // Docker may include additional exposed but unpublished image ports with null bindings.
        var active = ports.getBindings().entrySet().stream()
                .filter(entry -> entry.getValue() != null && entry.getValue().length > 0).toList();
        if (active.size() != 1 || !ExposedPort.tcp(instance.containerPort()).equals(active.getFirst().getKey())) {
            return false;
        }
        Ports.Binding[] bindings = active.getFirst().getValue();
        return bindings.length == 1 && bindings[0] != null && "127.0.0.1".equals(bindings[0].getHostIp())
                && instance.assignedHostPort().toString().equals(bindings[0].getHostPortSpec());
    }

    private CompletableFuture<Void> startContainer(String containerId) {
        return commandAwaitingEvent(containerId, EventAction.START, ComputeStatus.RUNNING,
                () -> dockerClient.startContainerCmd(containerId).exec());
    }

    @Override
    public CompletableFuture<Void> stop(Instance instance) {
        requireOpen();
        String containerId = getContainerId(instance);

        return commandAwaitingEvent(containerId, EventAction.DIE, ComputeStatus.STOPPED,
                () -> dockerClient.stopContainerCmd(containerId).exec());
    }

    private CompletableFuture<Void> commandAwaitingEvent(String containerId, EventAction action,
                                                         ComputeStatus expected, Runnable command) {
        CompletableFuture<Event> event = eventListener.waitFor(containerId, action);
        CompletableFuture<Void> result = new CompletableFuture<>();
        result.whenComplete((ignored, failure) -> {
            if (result.isCancelled()) {
                event.cancel(false);
            }
        });
        try {
            CompletableFuture<Void> commandCompletion = CompletableFuture.runAsync(() -> {
                if (!result.isDone() && !event.isCompletedExceptionally()) {
                    command.run();
                }
            }, computeExecutor);
            commandCompletion.handle((ignored, failure) -> failure)
                    .thenCompose(commandFailure -> {
                        if (commandFailure != null) {
                            // A timed-out event cannot be completed again. Keep the command's own failure.
                            event.completeExceptionally(commandFailure);
                            return resolveCommand(containerId, expected, commandFailure, false);
                        }
                        // A pending wait may complete on the event listener or the shared timeout thread.
                        boolean dispatchInspection = !event.isDone();
                        return event.handle((received, failure) -> failure)
                                .thenCompose(failure -> resolveCommand(containerId, expected, failure, dispatchInspection));
                    })
                    .whenComplete((ignored, failure) -> {
                        if (failure == null) {
                            result.complete(null);
                        } else {
                            result.completeExceptionally(failure);
                        }
                    });
        } catch (RuntimeException failure) {
            event.completeExceptionally(failure);
            result.completeExceptionally(failure);
        }
        return result;
    }

    private CompletableFuture<Void> resolveCommand(String containerId, ComputeStatus expected,
                                                   Throwable eventFailure, boolean dispatchInspection) {
        return observeContainerStatus(containerId, dispatchInspection, null)
                .handle((status, observationFailure) -> {
                    if (observationFailure != null) {
                        Throwable cause = eventFailure == null ? observationFailure : eventFailure;
                        throw new ComputeOutcomeException("Unable to determine Docker command outcome", null, cause);
                    }
                    if (expected == ComputeStatus.RUNNING && status == ComputeStatus.STOPPED
                            && bindConflict(eventFailure)) {
                        throw new PortAllocator.BindConflict();
                    }
                    if (status != expected) {
                        throw new ComputeOutcomeException("Docker command resulted in " + status + " instead of " + expected,
                                status, eventFailure);
                    }
                    return null;
                });
    }

    private static boolean bindConflict(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof DockerException && cause.getMessage() != null) {
                String message = cause.getMessage().toLowerCase(java.util.Locale.ROOT);
                return message.contains("port is already allocated") || message.contains("address already in use")
                        || message.contains("port is already in use");
            }
        }
        return false;
    }

    @Override
    public CompletableFuture<Void> delete(Instance instance) {
        requireOpen();
        var deletion = removeWorkload(instance);
        if (instance.networkId() == null) {
            return deletion;
        }
        return deletion.thenRunAsync(() -> new jc121f1.services.network.PrivateNetworks(dockerClient)
                .removeBridge(instance.networkId(), instance.id()), computeExecutor);
    }

    private CompletableFuture<Void> removeWorkload(Instance instance) {
        DockerContainer container = instanceToContainer.get(instance.id());
        if (container == null) {
            return CompletableFuture.completedFuture(null);
        }

        verifyImage(instance, container);
        return CompletableFuture.runAsync(() -> {
            try {
                dockerClient.removeContainerCmd(container.getId()).withForce(true).exec();
            } catch (NotFoundException ignored) {
                // A previous deletion may have completed before its metadata write failed.
            }
            instanceToContainer.computeIfPresent(instance.id(), (id, current) ->
                    current.getId().equals(container.getId()) ? null : current);
        }, computeExecutor);
    }

    @Override
    public Map<String, ComputeStatus> describeStatuses(List<Instance> instances) {
        requireOpen();
        return instances.stream()
                .collect(Collectors.toMap(Instance::id,
                        instance -> {
                    DockerContainer container = instanceToContainer.computeIfPresent(instance.id(),
                            (ignored, mapped) -> mapped.checkedFor(instance));
                    if (container == null) {
                        return ComputeStatus.MISSING;
                    }
                    return container.getStatus();
                }));
    }

    @Override
    public synchronized void close() throws Exception {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        // These connections belong to the backend; workloads survive process shutdown.
        // The injected executor is shared and must be shut down by its runtime owner.
        try (dockerClient; eventListener) {
            eventBus.unsubscribe(DockerContainerEvent.class, eventConsumer);
        }
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("Docker backend is closed");
        }
        if (!initialized) {
            throw new IllegalStateException("Docker backend is not initialized");
        }
    }

    private String getContainerId(Instance instance) {
        DockerContainer container = instanceToContainer.get(instance.id());
        if (container == null) {
            throw new IllegalStateException(
                    "No Docker container exists for instance " + instance.id()
            );
        }

        verifyImage(instance, container);
        return container.getId();
    }

    private static void verifyImage(Instance instance, DockerContainer container) {
        if (container.checkedFor(instance).getStatus() == ComputeStatus.IMAGE_MISMATCH) {
            throw new ComputeOutcomeException("Docker image does not match instance pin",
                    ComputeStatus.IMAGE_MISMATCH, null);
        }
    }

    public DockerInventory inventory() {
        requireOpen();
        return DockerInventory.from(dockerClient.listContainersCmd().withShowAll(true).exec());
    }

    /** Only called under the service's per-instance reconciliation exclusion. */
    public void refreshMapping(String id, DockerContainer observed) {
        requireOpen();
        if (observed == null) {
            instanceToContainer.remove(id);
        } else {
            instanceToContainer.put(id, observed);
        }
    }

    private CompletableFuture<Void> reconcileContainers() {
        return CompletableFuture.runAsync(() -> {
            List<Container> containers = dockerClient.listContainersCmd()
                    .withShowAll(true)
                    .exec();

            containers.forEach(container -> {
                String instanceId = container.getLabels().get(INSTANCE_LABEL_KEY);

                if (instanceId == null) {
                    return;
                }

                instanceToContainer.put(
                        instanceId,
                        DockerContainer.builder()
                                .id(container.getId())
                                .imageId(container.getImageId())
                                .awaitingPinCheck(true)
                                .name(container.getNames()[0])
                                .instanceId(instanceId)
                                .status(ComputeStatus.fromDockerContainer(container))
                                .build()
                );
            });
        }, computeExecutor);
    }

    private void handleDockerEvent(DockerContainerEvent event) {
        if (closed.get()) {
            return;
        }
        boolean health = event.action() == EventAction.HEALTHY || event.action() == EventAction.UNHEALTHY;
        if (instanceToContainer.values().stream().anyMatch(container -> container.getId().equals(event.containerId()))) {
            observeContainerStatus(event.containerId(), true, health ? event : null).exceptionally(error -> null);
        }
    }

    private CompletableFuture<ComputeStatus> observeContainerStatus(
            String containerId, boolean asynchronous, DockerContainerEvent healthEvent) {
        if (closed.get()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Docker backend is closed"));
        }
        AtomicLong revision = observationRevisions.computeIfAbsent(containerId, ignored -> new AtomicLong());
        long observedRevision = revision.incrementAndGet();
        java.util.function.Supplier<ComputeStatus> inspect = () -> {
            requireOpen();
            ComputeStatus observed;
            String health = null;
            try {
                InspectContainerResponse response = dockerClient.inspectContainerCmd(containerId).exec();
                Boolean running = response.getState().getRunning();
                if (running == null) {
                    throw new IllegalStateException("Docker inspection omitted the running state");
                }
                observed = running ? ComputeStatus.RUNNING : ComputeStatus.STOPPED;
                if (healthEvent != null && response.getState().getHealth() != null) {
                    health = response.getState().getHealth().getStatus();
                }
            } catch (NotFoundException missing) {
                observed = ComputeStatus.MISSING;
            }
            ComputeStatus finalObserved = observed;
            if (!closed.get() && revision.get() == observedRevision) {
                instanceToContainer.forEach((instanceId, original) -> {
                    if (original.getId().equals(containerId)) {
                        instanceToContainer.computeIfPresent(instanceId, (ignored, current) -> {
                            if (current.getStatus() == ComputeStatus.IMAGE_MISMATCH
                                    || !current.getId().equals(containerId) || revision.get() != observedRevision) {
                                return current;
                            }
                            return finalObserved == ComputeStatus.MISSING ? null
                                    : current.toBuilder().status(finalObserved).build();
                        });
                    }
                });
            }
            // A late event may describe a health transition that Docker has already reversed.
            if (healthEvent != null && observed == ComputeStatus.RUNNING
                    && healthEvent.action().name().equalsIgnoreCase(health)
                    && !closed.get() && revision.get() == observedRevision) {
                publishInstanceHealthEvent(healthEvent);
            }
            return observed;
        };
        try {
            if (asynchronous) {
                return CompletableFuture.supplyAsync(inspect, computeExecutor);
            }
            return CompletableFuture.completedFuture(inspect.get());
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private void publishInstanceHealthEvent(DockerContainerEvent event) {
        instanceToContainer.values().stream()
                .filter(container -> !container.isAwaitingPinCheck()
                        && container.getStatus() != ComputeStatus.IMAGE_MISMATCH
                        && container.getId().equals(event.containerId()))
                .findFirst()
                .ifPresent(container -> eventBus.publish(new InstanceHealthEvent(
                        container.getInstanceId(),
                        event.action()
                )));
    }
}
