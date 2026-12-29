package jc121f1.service.instance;

import com.fasterxml.jackson.databind.ObjectMapper;
import jc121f1.annotations.MiniCloudTest;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.authz.AuthorizationDecision;
import jc121f1.model.authz.ResourceReference;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.api.request.CreateInstanceRequest;
import jc121f1.model.instance.api.request.DeleteInstanceRequest;
import jc121f1.model.instance.api.request.StartInstanceRequest;
import jc121f1.model.instance.api.request.StopInstanceRequest;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.ImageResolver;
import jc121f1.services.instance.compute.PortAllocator;
import jc121f1.services.instance.events.SimpleEventBus;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.exceptions.ValidationException;
import jc121f1.services.instance.store.InstanceStore;
import org.assertj.core.api.Assertions;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@MiniCloudTest
class InstanceIdempotentCreateTest {
    private static final String CONFLICT_MESSAGE = "clientToken was already used with different parameters";
    private static final AuthenticatedSession ALICE =
            new AuthenticatedSession("a-alice", "u-alice", Session.SubjectType.USER);
    private static final AuthenticatedSession BOB =
            new AuthenticatedSession("a-bob", "u-bob", Session.SubjectType.USER);

    private InMemoryInstanceStore store;
    private CountingComputeBackend backend;
    private InstanceServiceImpl service;

    @BeforeEach
    void setUp() {
        store = new InMemoryInstanceStore();
        backend = new CountingComputeBackend();
        service = new InstanceServiceImpl(Clock.systemUTC(), backend, new SimpleEventBus(Runnable::run),
                store, new AllowAllAuthorization());
        service.initialize();
    }

    @AfterEach
    void tearDown() {
        service.close();
    }

    @Test
    void tokenlessCreatesKeepCreatingNewInstances() {
        Instance first = service.create(ALICE, request("plain-one", 1, 512, null));
        Instance second = service.create(ALICE, request("plain-two", 1, 512, null));

        Assertions.assertThat(first.id()).isNotEqualTo(second.id());
        Assertions.assertThat(store.list().join()).hasSize(2);
        Assertions.assertThat(backend.creates.get()).isEqualTo(2);
    }

    @Test
    void sameTokenAndParametersReturnTheHoldingInstanceWithoutBackendWork() {
        CreateInstanceRequest request = request("retry", 2, 1024, "retry-1");
        Instance first = service.create(ALICE, request);

        Instance repeated = service.create(ALICE, request);

        Assertions.assertThat(repeated.id()).isEqualTo(first.id());
        Assertions.assertThat(repeated.name()).isEqualTo("retry");
        Assertions.assertThat(store.list().join()).containsExactly(repeated);
        Assertions.assertThat(backend.creates.get()).isEqualTo(1);
        Assertions.assertThat(backend.starts.get()).isEqualTo(1);
    }

    @Test
    void automaticPortReplaysAllocationAndConflictsWithAnExplicitPort() throws Exception {
        var launch = new ObjectMapper().readValue("""
                {"name":"app","cpu":1,"memory":64,"clientToken":"web","containerPort":8080}
                """, CreateInstanceRequest.class);
        Instance first = service.create(ALICE, launch);
        Assertions.assertThat(first.hostPort()).isNull();
        Assertions.assertThat(first.hostAddress()).isEqualTo("127.0.0.1");
        Assertions.assertThat(first.assignedHostPort()).isEqualTo(50123);
        Assertions.assertThat(service.create(ALICE, launch).assignedHostPort()).isEqualTo(50123);
        for (var changed : List.of(launch.toBuilder().hostPort(50123).build(),
                launch.toBuilder().containerPort(8081).build())) {
            Assertions.assertThatThrownBy(() -> service.create(ALICE, changed)).isInstanceOf(ConflictException.class);
        }
        Assertions.assertThat(backend.allocations.get()).isOne();
        Assertions.assertThat(backend.creates.get()).isOne();
    }

    @Test
    void bindRaceReleasesOnlyNewReservationAndContainer() {
        var original = service.create(ALICE, request("other", 1, 64, "other"));
        var launch = request("app", 1, 64, "retry").toBuilder().containerPort(80).hostPort(5050).build();
        backend.bindConflict = true;
        Assertions.assertThatThrownBy(() -> service.create(ALICE, launch))
                .isInstanceOf(ConflictException.class).hasMessage("Host port is already in use");
        Assertions.assertThat(backend.deleted.name()).isEqualTo("app");
        Assertions.assertThat(backend.deleted.state()).isEqualTo(InstanceState.DELETING);
        Assertions.assertThat(store.list().join()).extracting(Instance::id).containsExactly(original.id());
        backend.bindConflict = false;
        Assertions.assertThat(service.create(ALICE, launch).assignedHostPort()).isEqualTo(5050);
    }

    @Test
    void occupiedPortOnRestartKeepsTheStoppedContainerAndCanRetry() {
        var launch = request("app", 1, 64, "retry").toBuilder().containerPort(80).hostPort(5050).build();
        Instance created = service.create(ALICE, launch);
        service.stop(ALICE, StopInstanceRequest.builder().instanceId(created.id()).build());
        var start = StartInstanceRequest.builder().instanceId(created.id()).build();
        backend.bindConflict = true;
        Assertions.assertThatThrownBy(() -> service.start(ALICE, start))
                .isInstanceOf(ConflictException.class).hasMessage("Host port is already in use");
        Instance stopped = service.create(ALICE, launch);
        Assertions.assertThat(stopped.state()).isEqualTo(InstanceState.STOPPED);
        Assertions.assertThat(stopped.id()).isEqualTo(created.id());
        Assertions.assertThat(stopped.assignedHostPort()).isEqualTo(5050);
        backend.bindConflict = false;
        service.start(ALICE, start);
        Assertions.assertThat(service.create(ALICE, launch).state()).isEqualTo(InstanceState.RUNNING);
        Assertions.assertThat(backend.deleted).isNull();
        Assertions.assertThat(backend.allocations.get()).isOne();
        Assertions.assertThat(backend.creates.get()).isOne();
    }

    @Test
    void uncertainPublicationIsNotAcknowledgedOrDeleted() {
        var launch = request("app", 1, 64, "retry").toBuilder().containerPort(80).hostPort(5050).build();
        backend.unverified = true;
        Assertions.assertThatThrownBy(() -> service.create(ALICE, launch))
                .isInstanceOf(IllegalStateException.class).hasMessage("Published start was not confirmed");
        Assertions.assertThat(store.list().join()).extracting(Instance::state).containsExactly(InstanceState.STARTING);
        Assertions.assertThat(backend.deleted).isNull();
    }

    @Test
    void invalidPortsNeverResolveAnImage() {
        var base = request("app", 1, 64, null);
        for (var invalid : List.of(base.toBuilder().hostPort(5000).build(),
                base.toBuilder().containerPort(0).build(), base.toBuilder().containerPort(65536).build(),
                base.toBuilder().containerPort(80).hostPort(443).build())) {
            Assertions.assertThatThrownBy(() -> service.create(ALICE, invalid)).isInstanceOf(ValidationException.class);
        }
        Assertions.assertThat(backend.resolutions.get()).isZero();
    }

    @Test
    void launchIntentUsesOrderedArgumentsAndUnorderedEnvironment() throws Exception {
        var mapper = new ObjectMapper();
        CreateInstanceRequest launch = mapper.readValue("""
                {"name":"app","cpu":1,"memory":64,"clientToken":"run","command":"/bin/echo",
                 "args":["two words","$literal"],"env":{"LANG":"C","MODE":"test"}}
                """, CreateInstanceRequest.class);
        Instance first = service.create(ALICE, launch);
        Assertions.assertThat(first.command()).isEqualTo("/bin/echo");
        Assertions.assertThat(first.args()).containsExactly("two words", "$literal");
        Assertions.assertThat(first.env()).containsEntry("MODE", "test");
        var reversed = new java.util.LinkedHashMap<String, String>();
        reversed.put("MODE", "test");
        reversed.put("LANG", "C");
        Assertions.assertThat(service.create(ALICE, launch.toBuilder().env(reversed).build()).id())
                .isEqualTo(first.id());
        for (var changed : List.of(launch.toBuilder().command("/bin/date").build(),
                launch.toBuilder().args(launch.args().reversed()).build(),
                launch.toBuilder().env(Map.of("LANG", "C", "MODE", "other")).build(),
                launch.toBuilder().cpu(2).build(), launch.toBuilder().memory(128).build())) {
            Assertions.assertThatThrownBy(() -> service.create(ALICE, changed)).isInstanceOf(ConflictException.class);
        }
        Assertions.assertThat(backend.resolutions.get()).isOne();
    }

    @Test
    void invalidLaunchFailsBeforeResolutionWithoutEchoingValues() throws Exception {
        var valid = request("app", 1, 64, null);
        for (var invalid : List.of(valid.toBuilder().name("bad/name").build(),
                valid.toBuilder().cpu(Integer.MAX_VALUE).build(), valid.toBuilder().memory(Integer.MAX_VALUE).build(),
                valid.toBuilder().command(" ").build(), valid.toBuilder().args(List.of("x".repeat(4097))).build(),
                valid.toBuilder().args(java.util.Collections.nCopies(17, "x".repeat(4096))).build(),
                valid.toBuilder().env(Map.of("BAD=KEY", "private")).build(),
                valid.toBuilder().env(Map.of("API_TOKEN", "private")).build(),
                valid.toBuilder().env(Map.of("VALUE", "private\0")).build(),
                new ObjectMapper().readValue("""
                        {"name":"app","cpu":1,"memory":64,"args":[123]}
                        """, CreateInstanceRequest.class))) {
            Assertions.assertThatThrownBy(() -> service.create(ALICE, invalid))
                    .isInstanceOf(ValidationException.class).hasMessageNotContaining("private");
        }
        Assertions.assertThat(backend.resolutions.get()).isZero();
        Assertions.assertThat(store.list().join()).isEmpty();
    }

    @Test
    void movedTagAndChangedImageNeverResolveAgainForHeldToken() {
        CreateInstanceRequest request = CreateInstanceRequest.builder().name("app").cpu(1).memory(128)
                .image(Instance.LEGACY_IMAGE).clientToken("token").build();
        Instance first = service.create(ALICE, request);
        Assertions.assertThat(first.image()).isEqualTo(Instance.LEGACY_IMAGE);
        Assertions.assertThat(first.imageDigest()).isEqualTo(backend.digest);
        backend.digest = "sha256:" + "b".repeat(64);
        Assertions.assertThat(service.create(ALICE, request).imageDigest()).isEqualTo(first.imageDigest());
        CreateInstanceRequest changed = CreateInstanceRequest.builder().name("app").cpu(1).memory(128)
                .image("different:tag").clientToken("token").build();
        Assertions.assertThatThrownBy(() -> service.create(ALICE, changed)).isInstanceOf(ConflictException.class);
        Assertions.assertThat(backend.resolutions.get()).isOne();
        Assertions.assertThat(backend.creates.get()).isOne();
    }

    @Test
    void failedPolicyAndPullLeaveTokenAndNameFree() {
        CreateInstanceRequest denied = CreateInstanceRequest.builder().name("app").cpu(1).memory(128)
                .image("jc121f1/alpine:latest").clientToken("token").build();
        Assertions.assertThatThrownBy(() -> service.create(ALICE, denied))
                .isInstanceOf(ValidationException.class).hasMessage("Image is not allowed");
        Assertions.assertThat(backend.resolutions.get()).isZero();
        backend.digest = null;
        CreateInstanceRequest allowed = request("app", 1, 128, "token");
        Assertions.assertThatThrownBy(() -> service.create(ALICE, allowed)).isInstanceOf(ValidationException.class);
        Assertions.assertThat(store.list().join()).isEmpty();
        Assertions.assertThat(backend.creates.get()).isZero();
        backend.digest = "sha256:" + "a".repeat(64);
        Assertions.assertThat(service.create(ALICE, allowed).imageDigest()).isEqualTo(backend.digest);
    }

    @Test
    void sameTokenWithDifferentParametersConflictsWithoutCreating() {
        Instance first = service.create(ALICE, request("retry", 2, 1024, "retry-1"));

        Assertions.assertThatThrownBy(() -> service.create(ALICE, request("retry", 4, 1024, "retry-1")))
                .isInstanceOf(ConflictException.class).hasMessage(CONFLICT_MESSAGE);
        Assertions.assertThatThrownBy(() -> service.create(ALICE, request("other", 2, 1024, "retry-1")))
                .isInstanceOf(ConflictException.class).hasMessage(CONFLICT_MESSAGE);
        Assertions.assertThat(store.list().join()).extracting(Instance::id).containsExactly(first.id());
        Assertions.assertThat(backend.creates.get()).isEqualTo(1);
    }

    @Test
    void tokensAreScopedToTheCallingAccount() {
        Instance alice = service.create(ALICE, request("alice", 1, 512, "shared"));
        Instance bob = service.create(BOB, request("bob", 1, 512, "shared"));

        Assertions.assertThat(bob.id()).isNotEqualTo(alice.id());
        Assertions.assertThat(store.list().join()).hasSize(2);
        Assertions.assertThat(backend.creates.get()).isEqualTo(2);
    }

    @Test
    void deletingTheHolderReleasesItsToken() {
        CreateInstanceRequest request = request("retry", 1, 512, "retry-1");
        Instance first = service.create(ALICE, request);

        service.delete(ALICE, DeleteInstanceRequest.builder().instanceId(first.id()).build());
        Instance recreated = service.create(ALICE, request);

        Assertions.assertThat(recreated.id()).isNotEqualTo(first.id());
        Assertions.assertThat(store.list().join()).extracting(Instance::id).containsExactly(recreated.id());
        Assertions.assertThat(backend.creates.get()).isEqualTo(2);
    }

    @Test
    void aFreshTokenCannotBypassAnExistingNameConflict() {
        Instance first = service.create(ALICE, request("taken", 1, 512, "retry-1"));

        Assertions.assertThatThrownBy(() -> service.create(ALICE, request("taken", 1, 512, "retry-2")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("taken")
                .hasMessageNotContaining(CONFLICT_MESSAGE);
        Assertions.assertThat(store.list().join()).extracting(Instance::id).containsExactly(first.id());
        Assertions.assertThat(backend.creates.get()).isEqualTo(1);
    }

    @Test
    void parallelCreatesWithOneTokenMakeExactlyOneInstance() throws Exception {
        CreateInstanceRequest request = request("parallel", 2, 1024, "parallel-1");
        int callers = 8;
        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Instance>> futures = new ArrayList<>();
            for (int index = 0; index < callers; index++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    return service.create(ALICE, request);
                }));
            }
            gate.countDown();

            List<Instance> results = new ArrayList<>();
            for (Future<Instance> future : futures) {
                results.add(future.get());
            }

            Assertions.assertThat(results).extracting(Instance::id).containsOnly(results.getFirst().id());
            Assertions.assertThat(store.list().join()).extracting(Instance::id)
                    .containsExactly(results.getFirst().id());
            Assertions.assertThat(backend.creates.get()).isEqualTo(1);
            Assertions.assertThat(backend.starts.get()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aWaitingDuplicateReturnsTheCurrentStateOfTheHolder() throws Exception {
        CreateInstanceRequest request = request("parallel", 2, 1024, "parallel-1");

        ConcurrentCreates creates = createWhileAnotherIsInProgress(request, request);

        Instance first = creates.first().get(5, TimeUnit.SECONDS);
        Instance second = creates.second().get(5, TimeUnit.SECONDS);
        Assertions.assertThat(second.id()).isEqualTo(first.id());
        Assertions.assertThat(second.state()).isEqualTo(InstanceState.RUNNING);
        Assertions.assertThat(second).isEqualTo(store.get(first.id()).join().orElseThrow());
        Assertions.assertThat(backend.creates.get()).isEqualTo(1);
    }

    @Test
    void aWaitingCreateIsNotRejectedForTheOtherRequestsNameConflict() throws Exception {
        service.create(ALICE, request("taken", 1, 512, null));

        ConcurrentCreates creates = createWhileAnotherIsInProgress(
                request("taken", 1, 512, "shared"), request("free", 1, 512, "shared"));

        Assertions.assertThatThrownBy(() -> creates.first().get(5, TimeUnit.SECONDS))
                .hasCauseInstanceOf(ConflictException.class);
        Assertions.assertThat(creates.second().get(5, TimeUnit.SECONDS).name()).isEqualTo("free");
        Assertions.assertThat(store.list().join()).extracting(Instance::name)
                .containsExactlyInAnyOrder("taken", "free");
    }

    @Test
    void aStoredCreateWhoseResponseIsLostStillStarts() {
        store.loseNextResponse = true;

        Instance created = service.create(ALICE, request("lost", 1, 512, "lost-1"));

        Assertions.assertThat(store.list().join()).extracting(Instance::id).containsExactly(created.id());
        Assertions.assertThat(store.get(created.id()).join().orElseThrow().state()).isEqualTo(InstanceState.RUNNING);
        Assertions.assertThat(backend.starts.get()).isEqualTo(1);
    }

    @Test
    void losingTheRaceToAnotherProcessReturnsItsInstance() {
        CreateInstanceRequest request = request("raced", 1, 512, "raced-1");
        Instance other = Instance.builder().id("i-other").accountId(ALICE.accountId()).name("raced").cpu(1)
                .memory(512).state(InstanceState.RUNNING).clientToken("raced-1").build();
        store.beforeCreate = () -> {
            store.beforeCreate = () -> { };
            store.insert(other);
        };

        Assertions.assertThat(service.create(ALICE, request).id()).isEqualTo("i-other");
        Assertions.assertThat(backend.creates.get()).isZero();
    }

    @Test
    void theTokenStaysOutOfResponses() throws Exception {
        Instance created = service.create(ALICE, request("hidden", 1, 512, "secret-token"));

        Assertions.assertThat(created.clientToken()).isEqualTo("secret-token");
        Assertions.assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(created))
                .contains("hidden").doesNotContain("clientToken", "secret-token");
    }

    /** Holds the first create inside the store until the second one waits for it. */
    private ConcurrentCreates createWhileAnotherIsInProgress(
            CreateInstanceRequest first, CreateInstanceRequest second) throws Exception {
        CountDownLatch storing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        store.beforeCreate = () -> {
            store.beforeCreate = () -> { };
            storing.countDown();
            awaitUninterrupted(release);
        };
        CompletableFuture<Instance> firstResult = new CompletableFuture<>();
        CompletableFuture<Instance> secondResult = new CompletableFuture<>();
        Thread firstCaller = Thread.ofPlatform().daemon().start(() -> complete(firstResult, first));
        Assertions.assertThat(storing.await(5, TimeUnit.SECONDS)).isTrue();
        Thread secondCaller = Thread.ofPlatform().daemon().start(() -> complete(secondResult, second));
        try {
            Awaitility.await().atMost(Duration.ofSeconds(5))
                    .until(() -> secondCaller.getState() == Thread.State.WAITING);
        } finally {
            release.countDown();
        }
        firstCaller.join(Duration.ofSeconds(5));
        secondCaller.join(Duration.ofSeconds(5));
        return new ConcurrentCreates(firstResult, secondResult);
    }

    private void complete(CompletableFuture<Instance> result, CreateInstanceRequest request) {
        try {
            result.complete(service.create(ALICE, request));
        } catch (RuntimeException error) {
            result.completeExceptionally(error);
        }
    }

    private static void awaitUninterrupted(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private record ConcurrentCreates(CompletableFuture<Instance> first, CompletableFuture<Instance> second) {
    }

    @Test
    void nonStringAndMalformedTokensKeepTheExistingValidationShape() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        List<String> invalid = List.of("7", "\"\"", "\" retry-1\"", "\"a.b\"",
                "\"" + "a".repeat(65) + "\"");

        for (String tokenJson : invalid) {
            CreateInstanceRequest request = mapper.readValue("""
                    {"name":"invalid","cpu":1,"memory":512,"clientToken":%s}
                    """.formatted(tokenJson), CreateInstanceRequest.class);

            Assertions.assertThatThrownBy(() -> service.create(ALICE, request))
                    .isInstanceOfSatisfying(ValidationException.class, error ->
                            Assertions.assertThat(error.violations())
                                    .extracting(violation -> violation.field() + "/" + violation.code())
                                    .containsExactly("clientToken/invalid_format"));
        }
        Assertions.assertThat(store.list().join()).isEmpty();
        Assertions.assertThat(backend.creates.get()).isZero();
    }

    private static CreateInstanceRequest request(String name, int cpu, int memory, String token) {
        return CreateInstanceRequest.builder().name(name).cpu(cpu).memory(memory).clientToken(token).build();
    }

    private static final class AllowAllAuthorization implements AuthorizationService {
        @Override
        public AuthorizationDecision evaluate(
                AuthenticatedSession principal, String action, ResourceReference resource) {
            return new AuthorizationDecision(AuthorizationDecision.Outcome.ALLOW,
                    AuthorizationDecision.Reason.POLICY_ALLOW, List.of());
        }

        @Override
        public void authorize(AuthenticatedSession principal, String action, ResourceReference resource) {
        }
    }

    private static final class CountingComputeBackend implements ComputeBackend, ImageResolver, PortAllocator {
        private final AtomicInteger allocations = new AtomicInteger();
        private boolean bindConflict;
        private boolean unverified;
        private Instance deleted;
        private final AtomicInteger creates = new AtomicInteger();
        private final AtomicInteger starts = new AtomicInteger();
        private final AtomicInteger resolutions = new AtomicInteger();
        private String digest = "sha256:" + "a".repeat(64);

        @Override
        public int selectHostPort(Integer requested) {
            allocations.incrementAndGet();
            return requested == null ? 50123 : requested;
        }

        @Override
        public String resolveImage(String reference) {
            resolutions.incrementAndGet();
            if (digest == null) {
                throw new ValidationException("Image is unavailable");
            }
            return digest;
        }

        @Override
        public void initialize() {
        }

        @Override
        public CompletableFuture<Void> create(Instance instance) {
            creates.incrementAndGet();
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> start(Instance instance) {
            starts.incrementAndGet();
            if (unverified) {
                return CompletableFuture.failedFuture(new jc121f1.services.instance.compute.ComputeOutcomeException(
                        "Cannot verify published port", null, null));
            }
            if (bindConflict) {
                return CompletableFuture.failedFuture(new PortAllocator.BindConflict());
            }
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> stop(Instance instance) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> delete(Instance instance) {
            deleted = instance;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public Map<String, ComputeStatus> describeStatuses(List<Instance> instances) {
            return instances.stream().collect(Collectors.toMap(Instance::id, ignored -> ComputeStatus.RUNNING));
        }

        @Override
        public void close() {
        }
    }

    private static final class InMemoryInstanceStore implements InstanceStore {
        private final Map<String, Instance> byId = new ConcurrentHashMap<>();
        private final Map<String, String> idByName = new ConcurrentHashMap<>();
        private final Map<String, String> idByToken = new ConcurrentHashMap<>();
        private volatile Runnable beforeCreate = () -> { };
        private volatile boolean loseNextResponse;

        @Override
        public synchronized CompletableFuture<Optional<Instance>> get(String id) {
            return CompletableFuture.completedFuture(Optional.ofNullable(byId.get(id)));
        }

        @Override
        public CompletableFuture<Optional<Instance>> get(String id, boolean consistentRead) {
            return get(id);
        }

        @Override
        public CompletableFuture<List<Instance>> list() {
            return CompletableFuture.completedFuture(List.copyOf(byId.values()));
        }

        @Override
        public CompletableFuture<Instance> create(Instance item) {
            beforeCreate.run();
            CompletableFuture<Instance> inserted = insert(item);
            if (loseNextResponse) {
                loseNextResponse = false;
                return CompletableFuture.failedFuture(new IllegalStateException("response lost"));
            }
            return inserted;
        }

        private synchronized CompletableFuture<Instance> insert(Instance item) {
            if (idByName.containsKey(item.name())) {
                return CompletableFuture.failedFuture(new ConflictException("name is already in use"));
            }
            String tokenKey = tokenKey(item);
            if (tokenKey != null && idByToken.containsKey(tokenKey)) {
                return CompletableFuture.failedFuture(new ConflictException("token is already in use"));
            }
            byId.put(item.id(), item);
            idByName.put(item.name(), item.id());
            if (tokenKey != null) {
                idByToken.put(tokenKey, item.id());
            }
            return CompletableFuture.completedFuture(item);
        }

        @Override
        public synchronized CompletableFuture<Instance> update(Instance previous, Instance updated) {
            Instance current = byId.get(previous.id());
            if (current == null) {
                return CompletableFuture.failedFuture(new ConflictException("instance changed concurrently"));
            }
            long revision = current.revision() == null ? 1 : current.revision() + 1;
            Instance versioned = updated.toBuilder().revision(revision).build();
            byId.put(versioned.id(), versioned);
            return CompletableFuture.completedFuture(versioned);
        }

        @Override
        public synchronized CompletableFuture<Void> delete(Instance instance) {
            Instance current = byId.remove(instance.id());
            if (current == null) {
                return CompletableFuture.failedFuture(new ConflictException("instance changed concurrently"));
            }
            idByName.remove(current.name(), current.id());
            String tokenKey = tokenKey(current);
            if (tokenKey != null) {
                idByToken.remove(tokenKey, current.id());
            }
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Optional<Instance>> getByName(String name) {
            return CompletableFuture.completedFuture(Optional.ofNullable(idByName.get(name)).map(byId::get));
        }

        @Override
        public CompletableFuture<Optional<Instance>> getByClientToken(String accountId, String clientToken) {
            String key = accountId + "#" + clientToken;
            return CompletableFuture.completedFuture(Optional.ofNullable(idByToken.get(key)).map(byId::get));
        }

        private static String tokenKey(Instance instance) {
            return instance.clientToken() == null ? null : instance.accountId() + "#" + instance.clientToken();
        }
    }
}
