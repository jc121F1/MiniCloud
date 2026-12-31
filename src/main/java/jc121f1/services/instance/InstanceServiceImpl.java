package jc121f1.services.instance;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.authz.AuthorizationDecision;
import jc121f1.model.authz.ResourceReference;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.authorization.InstanceAction;
import jc121f1.services.instance.authorization.InstanceResourceType;
import jc121f1.model.instance.InstanceDiagnostics;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.api.request.CreateInstanceRequest;
import jc121f1.model.instance.api.request.DeleteInstanceRequest;
import jc121f1.model.instance.api.request.GetInstanceRequest;
import jc121f1.model.instance.api.request.ListInstanceRequest;
import jc121f1.model.instance.api.request.StartInstanceRequest;
import jc121f1.model.instance.api.request.StopInstanceRequest;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.DiagnosticsReader;
import jc121f1.services.instance.compute.ImageResolver;
import jc121f1.services.instance.compute.PortAllocator;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.compute.ComputeOutcomeException;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.events.InstanceHealthEvent;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import jc121f1.services.instance.exceptions.ValidationException;
import jc121f1.services.instance.store.InstanceStore;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import jc121f1.services.volume.AttachmentCatalog;
import jc121f1.services.auth.KeyPairService;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.function.Consumer;

@Slf4j
public class InstanceServiceImpl implements InstanceService, AutoCloseable {
    public static final Duration DEFAULT_STARTUP_DEADLINE = Duration.ofSeconds(120);
    public static final Duration DEFAULT_SHUTDOWN_DRAIN_DEADLINE = Duration.ofSeconds(5);
    private final ImagePolicy images = ImagePolicy.configured();
    private final Clock clock;
    private final AttachmentCatalog attachments;
    private final KeyPairService keyPairs;
    private final Duration startupDeadline;
    private final Duration shutdownDrainDeadline;

    private final ComputeBackend computeBackend;

    private final EventBus eventBus;

    private final InstanceStore instanceStore;
    private final AuthorizationService authorizationService;
    private final Consumer<InstanceHealthEvent> healthConsumer = this::handleHealthEvent;
    private CompletableFuture<Void> initialization;
    private final LifecycleActivity activity = new LifecycleActivity();
    private InstanceReconciler reconciler;
    private boolean initialized;
    private final ReadinessReader readiness;
    private boolean subscribed;
    private volatile boolean closed;
    private volatile long startupDeadlineNanos;
    private final Set<CompletableFuture<Void>> inFlightOperations = ConcurrentHashMap.newKeySet();
    private final Map<String, CompletableFuture<Void>> inFlightTokenCreates = new ConcurrentHashMap<>();

    public InstanceServiceImpl(Clock clock, ComputeBackend computeBackend, EventBus eventBus,
                               InstanceStore instanceStore, AuthorizationService authorizationService) {
        this(clock, computeBackend, eventBus, instanceStore, authorizationService,
                DEFAULT_STARTUP_DEADLINE, DEFAULT_SHUTDOWN_DRAIN_DEADLINE);
    }

    public InstanceServiceImpl(Clock clock, ComputeBackend computeBackend, EventBus eventBus,
                               InstanceStore instanceStore, AuthorizationService authorizationService,
                               Duration startupDeadline) {
        this(clock, computeBackend, eventBus, instanceStore, authorizationService,
                startupDeadline, DEFAULT_SHUTDOWN_DRAIN_DEADLINE);
    }

    public InstanceServiceImpl(Clock clock, ComputeBackend computeBackend, EventBus eventBus,
                               InstanceStore instanceStore, AuthorizationService authorizationService,
                               Duration startupDeadline, Duration shutdownDrainDeadline) {
        this(clock, computeBackend, eventBus, instanceStore, authorizationService, startupDeadline,
                shutdownDrainDeadline, null, null);
    }

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Shared service dependencies")
    public InstanceServiceImpl(Clock clock, ComputeBackend computeBackend, EventBus eventBus,
                               InstanceStore instanceStore, AuthorizationService authorizationService,
                               Duration startupDeadline, Duration shutdownDrainDeadline,
                               AttachmentCatalog attachments, KeyPairService keyPairs) {
        this.attachments = attachments;
        this.keyPairs = keyPairs;
        if (Objects.requireNonNull(startupDeadline, "startupDeadline").isZero()
                || startupDeadline.isNegative()) {
            throw new IllegalArgumentException("Startup deadline must be positive");
        }
        if (Objects.requireNonNull(shutdownDrainDeadline, "shutdownDrainDeadline").isNegative()) {
            throw new IllegalArgumentException("Shutdown drain deadline cannot be negative");
        }
        this.clock = clock;
        this.computeBackend = computeBackend;
        this.eventBus = eventBus;
        this.instanceStore = instanceStore;
        this.readiness = new ReadinessReader(computeBackend, instanceStore);
        this.authorizationService = authorizationService;
        this.startupDeadline = startupDeadline;
        this.shutdownDrainDeadline = shutdownDrainDeadline;
    }

    /** Called by the runtime before opening the instance HTTP listener. */
    public void initialize() {
        CompletableFuture<Void> initializationAttempt;
        boolean initializeHere = false;
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("Instance service is closed");
            }
            if (initialized) {
                return;
            }
            if (initialization == null) {
                initialization = new CompletableFuture<>();
                initializeHere = true;
            }
            initializationAttempt = initialization;
        }
        if (!initializeHere) {
            initializationAttempt.join();
            return;
        }
        try {
            synchronized (this) {
                if (closed) {
                    throw new IllegalStateException("Instance service is closed");
                }
                subscribed = true;
                eventBus.subscribe(InstanceHealthEvent.class, healthConsumer);
            }
            startupDeadlineNanos = System.nanoTime() + startupDeadline.toNanos();
            // A completed store future can run the entire recovery chain inline, before orTimeout is installed.
            CompletableFuture.completedFuture(null)
                    .thenComposeAsync(ignored -> reconcileExistingInstances(), Thread::startVirtualThread)
                    .orTimeout(startupDeadline.toNanos(), TimeUnit.NANOSECONDS)
                    .join();
            requireRecoveryActive();
            synchronized (this) {
                if (closed) {
                    throw new IllegalStateException("Instance service is closed");
                }
                if (computeBackend instanceof DockerComputeBackend docker) {
                    reconciler = new InstanceReconciler(instanceStore, docker, eventBus, activity);
                    reconciler.start(Long.parseLong(System.getProperty(
                            "minicloud.instance.reconcile-interval-seconds", "60")));
                }
                initialized = true;
            }
            initializationAttempt.complete(null);
        } catch (RuntimeException | Error startupFailure) {
            Throwable failure = startupFailure;
            while (failure instanceof CompletionException && failure.getCause() != null) {
                failure = failure.getCause();
            }
            try {
                close();
            } catch (RuntimeException cleanupFailure) {
                if (cleanupFailure != failure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            if (failure instanceof Error error) {
                initializationAttempt.completeExceptionally(failure);
                throw error;
            }
            initializationAttempt.completeExceptionally(failure);
            throw operationFailure(failure);
        }
    }

    @Override
    public void close() {
        boolean unsubscribe;
        synchronized (this) {
            if (closed) {
                return;
            }
            if (reconciler != null) {
                reconciler.close();
            }
            closed = true;
            readiness.close();
            unsubscribe = subscribed;
            subscribed = false;
        }
        try {
            if (unsubscribe) {
                eventBus.unsubscribe(InstanceHealthEvent.class, healthConsumer);
            }
        } finally {
            drainOperations();
        }
    }

    private void drainOperations() {
        CompletableFuture<?>[] pending = inFlightOperations.toArray(CompletableFuture[]::new);
        if (pending.length == 0 || shutdownDrainDeadline.isZero()) {
            return;
        }
        try {
            CompletableFuture.allOf(pending).get(shutdownDrainDeadline.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException timeout) {
            log.warn("Shutdown drain deadline expired with {} instance operations still in flight", pending.length);
        } catch (ExecutionException ignored) {
            // Operation observers consume backend failures and should not block resource cleanup.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public Instance get(AuthenticatedSession caller, GetInstanceRequest request) {
        Objects.requireNonNull(caller, "caller");
        requireOpen();
        validateIdentifierRequest(request);
        if (request.hasInstanceId()) {
            Instance instance = instanceStore.get(request.instanceId()).join()
                    .orElseThrow(() -> new ResourceNotFoundException("Instance not found " + request.instanceId()));
            authorize(caller, InstanceAction.DESCRIBE, instance);
            return readiness.read(List.of(instance)).getFirst();
        } else {
            Instance instance = instanceStore.getByName(request.name()).join()
                    .orElseThrow(() -> new ResourceNotFoundException("Instance not found " + request.name()));
            authorize(caller, InstanceAction.DESCRIBE, instance);
            return readiness.read(List.of(instance)).getFirst();
        }
    }

    @Override
    public InstanceDiagnostics diagnose(AuthenticatedSession caller, String instanceId, int tail, Instant since) {
        Objects.requireNonNull(caller, "caller");
        requireOpen();
        validateIdentifierRequest(new GetInstanceRequest(instanceId, null));
        Instance instance = instanceStore.get(instanceId, true).join()
                .orElseThrow(() -> new ResourceNotFoundException("Instance not found: " + instanceId));
        authorize(caller, InstanceAction.READ_LOGS, instance);
        if (!(computeBackend instanceof DiagnosticsReader reader)) {
            throw new ValidationException("Backend does not support diagnostics");
        }
        return reader.readDiagnostics(instance, tail, since);
    }

    // V1 targets the primary key only. A missing ID must never select a different row by name.
    private void mutateById(AuthenticatedSession caller, String instanceId, Consumer<Instance> mutation) {
        Objects.requireNonNull(caller, "caller");
        requireOpen();
        validateIdentifierRequest(new GetInstanceRequest(instanceId, null));
        Instance target = instanceStore.get(instanceId, true).join()
                .orElseThrow(() -> new ResourceNotFoundException("Instance not found: " + instanceId));
        try {
            mutation.accept(target);
        } catch (ConflictException conflict) {
            // A principal allowed to mutate this resource may lack permission to describe its state.
            throw new ConflictException("Instance operation conflicts with the current configuration or state");
        }
    }

    private Instance get(String identifier) {
        Optional<Instance> instance = instanceStore.get(identifier).join();

        return instance.orElseGet(() -> instanceStore.getByName(identifier)
                .join()
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Instance not found: " + identifier
                        )
                ));

    }

    public AttachmentCatalog.Entry captureImage(AuthenticatedSession caller, String source, String token) {
        requireOpen();
        if (attachments == null || !(computeBackend instanceof DockerComputeBackend docker)
                || !source.matches("i-[a-f0-9-]{36}")) {
            throw new ValidationException("Unsupported image capture");
        }
        return attachments.derive(caller, AttachmentCatalog.Kind.IMAGE, source, token, () -> {
            // Replay does not need the source. A new request must establish ownership before exclusion.
            stoppedSource(caller, source);
            return id -> {
                activity.beginCapture(source);
                try {
                    return docker.customImages().capture(stoppedSource(caller, source), id);
                } finally {
                    activity.endCapture(source);
                }
            };
        });
    }

    private Instance stoppedSource(AuthenticatedSession caller, String source) {
        Instance row = instanceStore.get(source, true).join()
                .filter(record -> caller.accountId().equals(record.accountId()))
                .orElseThrow(() -> new ResourceNotFoundException("Instance unavailable"));
        authorize(caller, InstanceAction.DESCRIBE, row);
        if (row.state() != InstanceState.STOPPED) {
            throw new ConflictException("Stop the source before capture");
        }
        return row;
    }

    @Override
    public Instance create(AuthenticatedSession caller, CreateInstanceRequest request) {
        Objects.requireNonNull(caller, "caller");
        requireOpen();
        authorizationService.authorize(caller, InstanceAction.CREATE, accountResource(caller.accountId()));
        validateRequest(request);
        if (AttachmentCatalog.custom(request.image())) {
            if (attachments == null || !(computeBackend instanceof DockerComputeBackend)) {
                throw new ValidationException("Local images unavailable");
            }
            attachments.manage(caller, AttachmentCatalog.Kind.IMAGE);
        }
        if (request.instanceType() != null && (request.cpu() != null || request.memory() != null)) {
            throw new ValidationException("Choose instanceType or explicit cpu and memory",
                    List.of(new jc121f1.common.validation.FieldViolation("instanceType", "conflict")));
        }
        if (request.clientToken() == null) {
            return createNewInstance(caller, request, null);
        }
        return createWithClientToken(caller, request, request.clientToken());
    }

    private Instance createWithClientToken(
            AuthenticatedSession caller,
            CreateInstanceRequest request,
            String clientToken
    ) {
        String tokenKey = caller.accountId() + "#" + clientToken;
        CompletableFuture<Void> attempt = new CompletableFuture<>();
        CompletableFuture<Void> concurrentAttempt = inFlightTokenCreates.putIfAbsent(tokenKey, attempt);
        while (concurrentAttempt != null) {
            // Wait for the other create to end, then read what it left: its instance may have changed
            // state since, and its failure (such as a name conflict) says nothing about this request.
            concurrentAttempt.join();
            Optional<Instance> holder = instanceStore.getByClientToken(caller.accountId(), clientToken).join();
            if (holder.isPresent()) {
                return matchClientTokenHolder(holder.get(), request);
            }
            concurrentAttempt = inFlightTokenCreates.putIfAbsent(tokenKey, attempt);
        }
        try {
            return findOrCreateByClientToken(caller, request, clientToken);
        } finally {
            inFlightTokenCreates.remove(tokenKey, attempt);
            attempt.complete(null);
        }
    }

    private Instance findOrCreateByClientToken(
            AuthenticatedSession caller,
            CreateInstanceRequest request,
            String clientToken
    ) {
        Instance holder = instanceStore.getByClientToken(caller.accountId(), clientToken).join().orElse(null);
        if (holder != null) {
            return matchClientTokenHolder(holder, request);
        }

        Instance created = buildInstance(caller, request, clientToken);
        Instance returned = created.toBuilder().build();
        activity.enter(created.id());
        try {
            try {
                instanceStore.create(created).join();
            } catch (RuntimeException error) {
                // A concurrent create may have won the token (or the name) race.
                Instance concurrentHolder = instanceStore.getByClientToken(caller.accountId(), clientToken)
                        .join().orElse(null);
                if (concurrentHolder == null) {
                    RuntimeException cause = operationFailure(error);
                    if (cause instanceof ConflictException && request.containerPort() != null) {
                        throw new ConflictException("Instance name or host port is already in use");
                    }
                    if (cause instanceof ConflictException) {
                        throw new ConflictException("An instance with name '" + request.name() + "' already exists");
                    }
                    throw cause;
                }
                if (!concurrentHolder.id().equals(created.id())) {
                    return matchClientTokenHolder(concurrentHolder, request);
                }
                // This create was stored although its response was lost, so it still has to start.
            }
            start(created);
        } finally {
            activity.leave(created.id());
        }
        return returned;
    }

    private Instance matchClientTokenHolder(Instance holder, CreateInstanceRequest request) {
        if (!Objects.equals(holder.name(), request.name())
                || !Objects.equals(holder.instanceType(), request.instanceType())
                || (request.instanceType() == null && (holder.cpu() != request.cpu() || holder.memory() != request.memory()))
                || !Objects.equals(holder.volumeId(), request.volumeId())
                || !Objects.equals(holder.mountPath(), request.mountPath())
                || !Objects.equals(holder.networkId(), request.networkId())
                || !Objects.equals(holder.keyPairId(), request.keyPairId())
                || !holder.tags().equals(request.tags())
                || !Objects.equals(holder.command(), request.command())
                || !holder.args().equals(request.args())
                || !holder.env().equals(request.env())
                || !Objects.equals(holder.containerPort(), request.containerPort())
                || !Objects.equals(holder.hostPort(), request.hostPort())
                || !Objects.equals(Boolean.TRUE.equals(holder.imageExplicit()) ? holder.image() : null, request.image())) {
            throw new ConflictException("clientToken was already used with different parameters");
        }
        return holder.copyOf();
    }

    private Instance createNewInstance(
            AuthenticatedSession caller,
            CreateInstanceRequest request,
            String clientToken
    ) {
        Instance created = buildInstance(caller, request, clientToken);
        Instance returned = created.toBuilder().build();
        persistAndStart(created);
        return returned;
    }

    private Instance buildInstance(
            AuthenticatedSession caller,
            CreateInstanceRequest request,
            String clientToken
    ) {
        request = LaunchValidation.resolveSize(request);
        LaunchValidation.check(request);
        if (request.env().containsKey("MINICLOUD_PUBLIC_KEY")) {
            throw new ValidationException("MINICLOUD_PUBLIC_KEY is reserved");
        }
        String publicKey = null;
        if (request.volumeId() != null || request.mountPath() != null || request.networkId() != null
                || request.keyPairId() != null) {
            if (attachments == null || !(computeBackend instanceof DockerComputeBackend)) {
                throw new ValidationException("Launch attachments unavailable");
            }
            if (request.volumeId() != null || request.mountPath() != null) {
                if (request.volumeId() == null || request.mountPath() == null
                        || !request.mountPath().matches("/(data|mnt|srv)(/[A-Za-z0-9_-]{1,64}){0,4}")) {
                    throw new ValidationException("Specify a volumeId and a safe mountPath under /data, /mnt or /srv");
                }
                attachments.authorizeUse(caller, AttachmentCatalog.Kind.VOLUME, request.volumeId());
            }
            if (request.networkId() != null) {
                if (request.containerPort() != null || request.hostPort() != null) {
                    throw new ValidationException("Private networks do not support published ports");
                }
                attachments.authorizeUse(caller, AttachmentCatalog.Kind.NETWORK, request.networkId());
            }
            if (request.keyPairId() != null) {
                publicKey = keyPairs.publicKeyForLaunch(caller, request.keyPairId());
            }
        }
        boolean custom = AttachmentCatalog.custom(request.image());
        String image = custom ? request.image() : images.select(request.image());
        if (computeBackend instanceof DockerComputeBackend docker) {
            docker.validateLimits(request.cpu(), request.memory());
        }
        String digest = null;
        if (custom && computeBackend instanceof DockerComputeBackend docker) {
            String id = AttachmentCatalog.imageId(image);
            digest = attachments.imagePin(caller, id);
            if (!digest.equals(docker.customImages().resolve(id))) {
                throw new ConflictException("Captured image identity changed");
            }
        } else if (computeBackend instanceof ImageResolver resolver) {
            digest = Objects.requireNonNull(resolver.resolveImage(image), "Missing image digest");
        } else if (request.image() != null || !Instance.LEGACY_IMAGE.equals(image)) {
            throw new ValidationException("Backend does not support image selection");
        }
        requireOpen(); // A slow pull can outlive a shutdown.
        Integer assignedPort = null;
        if (request.containerPort() != null) {
            if (!(computeBackend instanceof PortAllocator allocator)) {
                throw new ValidationException("Backend does not support port publishing");
            }
            assignedPort = allocator.selectHostPort(request.hostPort());
        }
        return Instance.builder()
                .image(image)
                // Missing marker identifies historical rows. False records an omitted image even if the default moves.
                .imageExplicit(digest == null ? null : request.image() != null)
                .imageDigest(digest)
                .command(request.command())
                .args(request.args())
                .env(request.env())
                .instanceType(request.instanceType())
                .tags(request.tags())
                .launchPublicKey(publicKey)
                .volumeId(request.volumeId())
                .mountPath(request.mountPath())
                .networkId(request.networkId())
                .keyPairId(request.keyPairId())

                .containerPort(request.containerPort())
                .hostPort(request.hostPort())
                .assignedHostPort(assignedPort)
                .cpu(request.cpu())
                .name(request.name())
                .memory(request.memory())
                .clientToken(clientToken)
                .id("i-" + UUID.randomUUID())
                .accountId(caller.accountId())
                .state(InstanceState.STARTING)
                .createdAt(clock.instant())
                .build();
    }

    private void persistAndStart(Instance createdInstance) {
        activity.enter(createdInstance.id());
        try {
            try {
                instanceStore.create(createdInstance).join();
            } catch (CompletionException failure) {
                if (operationFailure(failure) instanceof jc121f1.services.instance.quota.QuotaExceededException quota) {
                    throw quota;
                }
                if (createdInstance.containerPort() != null && operationFailure(failure) instanceof ConflictException) {
                    throw new ConflictException("Instance name or host port is already in use");
                }
                throw failure;
            }
            start(createdInstance);
        } finally {
            activity.leave(createdInstance.id());
        }
    }

    private void start(Instance createdInstance) {
        Supplier<CompletableFuture<Void>> launch = () -> createInstance(createdInstance).thenCompose(ignored -> {
            requireOpen();
            return computeBackend.start(createdInstance);
        });
        launchAndObserve(createdInstance, launch, true);
    }

    private void launchAndObserve(Instance instance, Supplier<CompletableFuture<Void>> launch, boolean creating) {
        if (instance.containerPort() == null) {
            observeOperation(instance, launch, InstanceState.RUNNING);
            return;
        }
        // Docker binds on start. Do not acknowledge a published endpoint before learning the bind outcome.
        try {
            trackOperation(instance, () -> invokeBackend(launch).handle((ignored, failure) -> {
                if (failure != null && operationFailure(failure) instanceof PortAllocator.BindConflict) {
                    requireOpen();
                    if (!creating) {
                        // Preserve the stopped container, its allocation and the original client token.
                        return instanceStore.update(instance, instance.toBuilder().state(InstanceState.STOPPED).build())
                                .thenCompose(restored -> CompletableFuture.<Void>failedFuture(
                                        new ConflictException("Host port is already in use")));
                    }
                    // Reserve cleanup conditionally before touching the newly created container. A failed
                    // cleanup leaves DELETING, so restart can finish releasing all three unique locks.
                    return instanceStore.update(instance, instance.toBuilder()
                                    .state(InstanceState.DELETING).build())
                            .thenCompose(reserved -> deleteReservedInstance(reserved, false))
                            .thenCompose(deleted -> CompletableFuture.<Void>failedFuture(
                                    new ConflictException("Host port is already in use")));
                }
                CompletableFuture<Void> result = failure == null ? CompletableFuture.completedFuture(null)
                        : CompletableFuture.failedFuture(failure);
                return observeOperation(instance, result, InstanceState.RUNNING, false).thenRun(() -> {
                    if (failure != null) {
                        throw new IllegalStateException("Published start was not confirmed", failure);
                    }
                });
            }).thenCompose(result -> result)).join();
        } catch (CompletionException error) {
            throw operationFailure(error);
        }
    }

    @Override
    public List<Instance> list(AuthenticatedSession caller, ListInstanceRequest request) {
        Objects.requireNonNull(caller, "caller");
        requireOpen();
        authorizationService.authorize(caller, InstanceAction.LIST, accountResource(caller.accountId()));
        validateRequest(request);
        List<Instance> visible = instanceStore.list().join().stream()
                .filter(instance -> caller.accountId().equals(instance.accountId()))
                .filter(instance -> authorizationService.evaluate(caller, InstanceAction.DESCRIBE,
                        instanceResource(instance)).outcome() == AuthorizationDecision.Outcome.ALLOW)
                .toList();
        // Apply pagination after authorization and before any Docker observations.
        if (request.limit() != null) {
            visible = visible.stream().filter(row -> request.after() == null || row.id().compareTo(request.after()) > 0)
                    .sorted(java.util.Comparator.comparing(Instance::id)).limit(request.limit()).toList();
        }
        return readiness.read(visible);
    }

    private List<Instance> list() {
        return List.copyOf(instanceStore.list().join());
    }

    @Override
    public Instance delete(AuthenticatedSession caller, DeleteInstanceRequest request) {
        Objects.requireNonNull(caller, "caller");
        requireOpen();
        validateIdentifierRequest(request);
        String identifier = request.instanceId() == null ? request.name() : request.instanceId();
        return deleteInstanceForCaller(caller, get(identifier), identifier);
    }

    @Override
    public void deleteById(AuthenticatedSession caller, String instanceId) {
        mutateById(caller, instanceId, target -> deleteInstanceForCaller(caller, target, instanceId));
    }

    private Instance deleteInstanceForCaller(AuthenticatedSession caller, Instance remove, String identifier) {
        authorize(caller, InstanceAction.DELETE, remove);
        if (!remove.state().isDeletable()) {
            throw new ConflictException("Instance {" + identifier + "} has an operation in progress. "
                    + "Current state is {" + remove.state() + "}");
        }
        activity.enter(remove.id());
        try {
            Instance reserved = remove.state() == InstanceState.DELETING
                    ? remove : setInstanceState(remove, InstanceState.DELETING);

            try {
                trackOperation(reserved, () -> deleteReservedInstance(reserved, false)).join();
            } catch (CompletionException error) {
                throw operationFailure(error);
            }
        } finally {
            activity.leave(remove.id());
        }


        return remove;
    }

    private CompletableFuture<Void> deleteReservedInstance(Instance instance, boolean recovery) {
        // Keep DELETING after either failure: backend deletion may already have taken effect.
        return invokeBackend(() -> computeBackend.delete(instance))
                .thenCompose(ignored -> {
                    if (recovery) {
                        requireRecoveryActive();
                    } else {
                        requireOpen();
                    }
                    return instanceStore.delete(instance);
                });
    }

    @Override
    public Instance stop(AuthenticatedSession caller, StopInstanceRequest request) {
        Objects.requireNonNull(caller, "caller");
        requireOpen();
        validateIdentifierRequest(request);
        String identifier = request.instanceId() == null ? request.name() : request.instanceId();
        return stopInstanceForCaller(caller, get(identifier), identifier);
    }

    @Override
    public void stopById(AuthenticatedSession caller, String instanceId) {
        mutateById(caller, instanceId, target -> stopInstanceForCaller(caller, target, instanceId));
    }

    private Instance stopInstanceForCaller(AuthenticatedSession caller, Instance stop, String identifier) {
        authorize(caller, InstanceAction.STOP, stop);

        activity.enter(stop.id());
        try {
            if (stop.state().isStoppable()) {
                stop = setInstanceState(stop, InstanceState.STOPPING);
            } else {
                throw new ConflictException(
                        "Instance {" + identifier + "} is not in a stoppable state. " +
                                "Current state is {" + stop.state() + "}");
            }
            stopInstance(stop);
        } finally {
            activity.leave(stop.id());
        }

        return stop.copyOf();
    }

    @Override
    public Instance start(AuthenticatedSession caller, StartInstanceRequest request) {
        Objects.requireNonNull(caller, "caller");
        requireOpen();
        validateIdentifierRequest(request);
        String identifier = request.instanceId() == null ? request.name() : request.instanceId();
        return startInstanceForCaller(caller, get(identifier), identifier);
    }

    @Override
    public void startById(AuthenticatedSession caller, String instanceId) {
        mutateById(caller, instanceId, target -> startInstanceForCaller(caller, target, instanceId));
    }

    private Instance startInstanceForCaller(AuthenticatedSession caller, Instance start, String identifier) {
        authorize(caller, InstanceAction.START, start);
        activity.enter(start.id());
        try {
            if (start.state().isStartable()) {
                start = setInstanceState(start, InstanceState.STARTING);
            } else {
                throw new ConflictException(
                        "Instance {" + identifier + "} is not in a startable state. " +
                                "Current state is {" + start.state() + "}");
            }
            startInstance(start);
        } finally {
            activity.leave(start.id());
        }
        return start.copyOf();
    }

    private void startInstance(Instance instance) {
        launchAndObserve(instance, () -> computeBackend.start(instance), false);
    }

    private void authorize(AuthenticatedSession caller, InstanceAction action, Instance instance) {
        authorizationService.authorize(caller, action, instanceResource(instance));
    }

    private ResourceReference instanceResource(Instance instance) {
        return ResourceReference.of(InstanceAction.DESCRIBE.service(), instance.accountId(),
                InstanceResourceType.INSTANCE, instance.id());
    }

    private ResourceReference accountResource(String accountId) {
        return ResourceReference.of(InstanceAction.CREATE.service(), accountId,
                InstanceResourceType.ACCOUNT, accountId);
    }

    private CompletableFuture<Void> createInstance(Instance instance) {
        return computeBackend.create(instance);
    }

    private void stopInstance(Instance instance) {
        observeOperation(instance, () -> computeBackend.stop(instance), InstanceState.STOPPED);
    }

    private CompletableFuture<Void> invokeBackend(Supplier<CompletableFuture<Void>> operation) {
        try {
            return operation.get();
        } catch (RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private CompletableFuture<Void> trackOperation(Instance instance, Supplier<CompletableFuture<Void>> operation) {
        CompletableFuture<Void> marker = new CompletableFuture<>();
        synchronized (this) {
            requireOpen();
            activity.enter(instance.id());
            inFlightOperations.add(marker);
        }
        marker.whenComplete((ignored, error) -> activity.leave(instance.id()));
        // Register before dispatch, without holding the shutdown lock during backend or store calls.
        try {
            return operation.get().whenComplete((ignored, error) -> {
                marker.complete(null);
                inFlightOperations.remove(marker);
            });
        } catch (RuntimeException | Error failure) {
            marker.complete(null);
            inFlightOperations.remove(marker);
            throw failure;
        }
    }

    private void observeOperation(
            Instance instance, Supplier<CompletableFuture<Void>> operation, InstanceState success) {
        trackOperation(instance, () -> observeOperation(instance, invokeBackend(operation), success, false));
    }

    private CompletableFuture<Void> observeOperation(
            Instance instance, CompletableFuture<Void> operation, InstanceState success, boolean startupRecovery) {
        return operation.handle((ignored, error) -> {
            if (closed || (startupRecovery && System.nanoTime() - startupDeadlineNanos >= 0)) {
                // Shutdown or the startup deadline may end coordination while Docker work is still in flight.
                // Leave the reservation for startup reconciliation instead of guessing its outcome.
                return null;
            }
            if (error != null) {
                log.warn("Backend operation failed for instance {}", instance.id(), error);
            }
            try {
                InstanceState completionState = success;
                if (error != null) {
                    Throwable cause = error;
                    while (cause instanceof CompletionException && cause.getCause() != null) {
                        cause = cause.getCause();
                    }
                    if (cause instanceof ComputeOutcomeException outcome) {
                        if (outcome.observedStatus() == null) {
                            return null;
                        }
                        completionState = switch (outcome.observedStatus()) {
                            case RUNNING -> InstanceState.RUNNING;
                            case STOPPED -> InstanceState.STOPPED;
                            case MISSING -> InstanceState.MISSING;
                            case IMAGE_MISMATCH -> null;
                        };
                        if (completionState == null) {
                            return null;
                        }
                    } else if (uncertainTransportFailure(cause)) {
                        // The SDK can wrap a lost create response. Recovery must first discover the labeled container.
                        return null;
                    } else {
                        completionState = InstanceState.MISSING;
                    }
                }
                setInstanceState(instance, completionState);
            } catch (RuntimeException stateError) {
                // A stale completion must not overwrite a newer operation, even when its backend failed.
                log.warn("Unable to record operation completion for instance {}", instance.id(), stateError);
            }
            return null;
        });
    }

    private static boolean uncertainTransportFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException || cause instanceof TimeoutException || cause instanceof CancellationException) {
                return true;
            }
        }
        return false;
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Instance service is closed");
        }
    }

    private static <T> T validateRequest(T request) {
        return validateRequest(request, ignored -> { });
    }

    private static <T> T validateRequest(T request, java.util.function.Consumer<T> shapeValidator) {
        try {
            return jc121f1.common.validation.RequestValidator.validate(request, shapeValidator);
        } catch (jc121f1.common.validation.RequestValidationException error) {
            throw new ValidationException(error.getMessage(), error.violations());
        }
    }

    private static void validateIdentifierRequest(GetInstanceRequest request) {
        validateRequest(request, value -> validateIdentifier(value.name(), value.instanceId()));
    }

    private static void validateIdentifierRequest(DeleteInstanceRequest request) {
        validateRequest(request, value -> validateIdentifier(value.name(), value.instanceId()));
    }

    private static void validateIdentifierRequest(StopInstanceRequest request) {
        validateRequest(request, value -> validateIdentifier(value.name(), value.instanceId()));
    }

    private static void validateIdentifierRequest(StartInstanceRequest request) {
        validateRequest(request, value -> validateIdentifier(value.name(), value.instanceId()));
    }

    private static void validateIdentifier(String name, String instanceId) {
        jc121f1.common.validation.RequestValidator.requireAtLeastOne(
                name != null, "name", instanceId != null, "instanceId");
        List<jc121f1.common.validation.FieldViolation> violations = new java.util.ArrayList<>();
        if (name != null && name.isBlank()) {
            violations.add(new jc121f1.common.validation.FieldViolation("name", "required"));
        }
        if (instanceId != null && instanceId.isBlank()) {
            violations.add(new jc121f1.common.validation.FieldViolation("instanceId", "required"));
        }
        if (!violations.isEmpty()) {
            throw new jc121f1.common.validation.RequestValidationException(violations);
        }
    }

    private RuntimeException operationFailure(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause instanceof RuntimeException runtime ? runtime : new CompletionException(cause);
    }

    private void handleHealthEvent(InstanceHealthEvent event) {
        // Health events may arrive late. Invalidate an overlapping read, never change lifecycle intent.
        readiness.invalidate(event.instanceId());
    }

    private Instance replaceInstance(Instance previous, Instance newInstance) {
        if (previous == null || newInstance == null) {
            throw new IllegalArgumentException("Instances cannot be null");
        }

        try {
            return instanceStore.update(previous, newInstance).join();
        } catch (CompletionException error) {
            throw operationFailure(error);
        }
    }

    private Instance setInstanceState(
            Instance instance,
            InstanceState state
    ) {
        var updated = instance.toBuilder().state(state);
        if (computeBackend instanceof DockerComputeBackend) {
            if (state == InstanceState.STOPPING) {
                updated.stopRequested(true);
            } else if (state == InstanceState.STARTING) {
                updated.stopRequested(null);
            }
        }
        Instance result = replaceInstance(instance, updated.build());
        readiness.invalidate(instance.id());
        return result;
    }

    private void requireRecoveryActive() {
        requireOpen();
        if (System.nanoTime() - startupDeadlineNanos >= 0) {
            throw new CompletionException(new TimeoutException("Startup reconciliation deadline expired"));
        }
    }

    private CompletableFuture<Void> reconcileExistingInstances() {
        requireRecoveryActive();
        return instanceStore.list().thenCompose(instances -> {
            requireRecoveryActive();
            Map<String, ComputeStatus> statuses = instances.isEmpty()
                    ? Map.of() : computeBackend.describeStatuses(instances);
            CompletableFuture<Void> recovery = CompletableFuture.completedFuture(null);
            for (Instance instance : instances) {
                recovery = recovery.thenCompose(ignored -> {
                    requireRecoveryActive();
                    ComputeStatus status = statuses.getOrDefault(instance.id(), ComputeStatus.MISSING);
                    return reconcileInstance(instance, status);
                });
            }
            return recovery;
        });
    }

    private CompletableFuture<Void> reconcileInstance(Instance instance, ComputeStatus status) {
        if (status == ComputeStatus.IMAGE_MISMATCH) {
            log.warn("Deferring recovery for instance {} because the Docker image differs from its pin", instance.id());
            return CompletableFuture.completedFuture(null);
        }
        return switch (instance.state()) {
            case RUNNING -> reconcileRunning(instance, status);
            case STOPPED -> reconcileStopped(instance, status);
            case STARTING -> reconcileStarting(instance, status);
            case STOPPING -> reconcileStopping(instance, status);
            case MISSING -> reconcileMissing(instance, status);
            case DELETING -> deleteReservedInstance(instance, true);
        };
    }

    private CompletableFuture<Void> verifyRunningPublication(Instance instance) {
        if (instance.containerPort() != null && computeBackend instanceof DockerComputeBackend docker) {
            return invokeBackend(() -> docker.verifyPublication(instance));
        }
        return CompletableFuture.completedFuture(null);
    }

    private CompletableFuture<Void> reconcileRunning(Instance instance, ComputeStatus status) {
        if (status == ComputeStatus.RUNNING) {
            return verifyRunningPublication(instance).exceptionally(failure -> {
                requireRecoveryActive();
                if (operationFailure(failure) instanceof PortAllocator.PublicationMismatch) {
                    log.warn("Quarantining instance {} with mismatched published port", instance.id());
                    setInstanceState(instance, InstanceState.MISSING);
                } else {
                    log.warn("Deferring publication check for instance {}", instance.id(), failure);
                }
                return null;
            });
        }
        return instanceStore.update(instance, instance.toBuilder().state(InstanceState.STARTING).build())
                .thenCompose(reserved -> {
                    requireRecoveryActive();
                    return reconcileStarting(reserved, status);
                });
    }

    private CompletableFuture<Void> reconcileStopped(Instance instance, ComputeStatus status) {
        if (status == ComputeStatus.STOPPED) {
            return CompletableFuture.completedFuture(null);
        }
        return instanceStore.update(instance, instance.toBuilder().state(InstanceState.STOPPING).build())
                .thenCompose(reserved -> {
                    requireRecoveryActive();
                    return reconcileStopping(reserved, status);
                });
    }

    private CompletableFuture<Void> reconcileToRunning(Instance instance, ComputeStatus status) {
        if (status == ComputeStatus.RUNNING) {
            return verifyRunningPublication(instance);
        }
        switch (status) {
            case MISSING -> {
                return createInstance(instance)
                        .thenCompose(ignored -> {
                            requireRecoveryActive();
                            return computeBackend.start(instance);
                        });
            }
            case STOPPED -> {
                return computeBackend.start(instance);
            }
            default -> {
                return CompletableFuture.completedFuture(null);
            }
        }
    }

    private CompletableFuture<Void> reconcileStarting(
            Instance instance,
            ComputeStatus status) {

        return observeOperation(instance, invokeBackend(() -> reconcileToRunning(instance, status)),
                InstanceState.RUNNING, true);
    }

    private CompletableFuture<Void> reconcileStopping(
            Instance instance,
            ComputeStatus status) {
        if (status == ComputeStatus.MISSING) {
            return observeOperation(instance, CompletableFuture.completedFuture(null), InstanceState.MISSING, true);
        }
        return observeOperation(instance, invokeBackend(() -> reconcileToStopped(instance, status)),
                InstanceState.STOPPED, true);
    }

    private CompletableFuture<Void> reconcileMissing(Instance instance, ComputeStatus status) {
        return CompletableFuture.completedFuture(null);
    }

    private CompletableFuture<Void> reconcileToStopped(Instance instance, ComputeStatus status) {
        switch (status) {
            case RUNNING -> {
                return computeBackend.stop(instance);
            }
            default -> {
                return CompletableFuture.completedFuture(null);
            }
        }
    }

}
