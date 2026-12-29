package jc121f1.lab;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import jc121f1.dagger.instance.InstanceWebServiceComponent;
import jc121f1.model.auth.AuthenticateRequest;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.authz.AuthorizationDecision;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.auth.AuthService;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.events.SimpleEventBus;
import jc121f1.services.instance.exceptions.UnauthorizedException;
import jc121f1.services.instance.store.nosql.DynamoDbInstanceStore;
import jc121f1.wbs.exceptions.MiniCloudExceptionMapper;
import jc121f1.wbs.handlers.RootHandler;
import jc121f1.wbs.handlers.auth.AuthenticateHandler;
import jc121f1.wbs.handlers.instance.InstanceHandlers;
import jc121f1.wbs.services.InstanceWebService;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pinned evaluator suite for the MC-005 idempotent instance create slice (cases 1-15).
 *
 * <p>Requests go through the real instance HTTP routes, handlers, exception mapper and
 * InstanceServiceImpl. Persistence is the real DynamoDbInstanceStore on DynamoDB Local
 * (a fresh table per test). The compute backend is a fake that counts create and start calls.
 * Lab-owned: candidates must not edit this file; CI copies it from the pinned evaluator revision.
 */
@EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
@TestMethodOrder(MethodOrderer.MethodName.class)
class IdempotentCreateApiTest {
    static final String ACCOUNT_A = "a-lab-alpha";
    static final String ACCOUNT_B = "a-lab-beta";
    static final String TOKEN_A = "lab-token-a";
    static final String TOKEN_B = "lab-token-b";
    static final String CONFLICT_MESSAGE = "clientToken was already used with different parameters";
    private static final ObjectMapper JSON = new ObjectMapper();

    private Harness harness;

    @BeforeEach
    void setUp() {
        harness = Harness.start();
    }

    @AfterEach
    void tearDown() {
        harness.close();
    }

    @Test
    @DisplayName("1: no clientToken (absent or null) keeps today's behaviour")
    void case01_absentOrNullClientTokenCreatesANewInstance() throws Exception {
        String name = harness.uniqueName("plain");
        Reply first = harness.create(TOKEN_A, body(name, 2, 1024, null));
        assertThat(first.status()).as(first.toString()).isEqualTo(200);
        assertThat(first.json().path("id").asText()).startsWith("i-");
        assertThat(first.json().path("name").asText()).isEqualTo(name);

        String other = harness.uniqueName("plain-null");
        Reply second = harness.create(TOKEN_A, """
                {"name":"%s","cpu":2,"memory":1024,"clientToken":null}
                """.formatted(other));
        assertThat(second.status()).as(second.toString()).isEqualTo(200);
        assertThat(second.json().path("id").asText()).isNotEqualTo(first.json().path("id").asText());
        assertThat(harness.recordsNamed(name)).hasSize(1);
        assertThat(harness.recordsNamed(other)).hasSize(1);
        harness.awaitBackendCounts(2, 2);
    }

    @Test
    @DisplayName("2: a valid clientToken creates a new instance and the record carries it")
    void case02_validClientTokenCreatesANewInstance() throws Exception {
        String name = harness.uniqueName("retry");
        Reply reply = harness.create(TOKEN_A, body(name, 2, 1024, "retry-1"));
        assertThat(reply.status()).as(reply.toString()).isEqualTo(200);
        String id = reply.json().path("id").asText();
        assertThat(id).startsWith("i-");
        assertThat(reply.json().path("cpu").asInt()).isEqualTo(2);
        assertThat(reply.json().path("memory").asInt()).isEqualTo(1024);

        Map<String, AttributeValue> item = harness.rawItem(id);
        assertThat(item).containsKey("clientToken");
        assertThat(item.get("clientToken").s()).isEqualTo("retry-1");
        harness.awaitBackendCounts(1, 1);
    }

    @Test
    @DisplayName("3: repeating the exact request returns the same instance without creating again")
    void case03_exactRepeatReturnsTheOriginalInstance() throws Exception {
        String name = harness.uniqueName("retry");
        String request = body(name, 2, 1024, "retry-1");
        Reply first = harness.create(TOKEN_A, request);
        assertThat(first.status()).as(first.toString()).isEqualTo(200);
        String id = first.json().path("id").asText();
        harness.awaitState(id, "RUNNING");

        Reply repeat = harness.create(TOKEN_A, request);
        assertThat(repeat.status()).as(repeat.toString()).isEqualTo(200);
        assertThat(repeat.json().path("id").asText()).isEqualTo(id);
        assertThat(repeat.json().path("name").asText()).isEqualTo(name);
        assertThat(repeat.json().path("cpu").asInt()).isEqualTo(2);
        assertThat(repeat.json().path("memory").asInt()).isEqualTo(1024);
        assertThat(repeat.json().path("state").asText()).isEqualTo("RUNNING");

        assertThat(harness.recordsNamed(name)).hasSize(1);
        assertThat(harness.recordsForAccount(ACCOUNT_A)).hasSize(1);
        harness.assertBackendCountsStay(1, 1);
    }

    @Test
    @DisplayName("4: same token with a different cpu is a 409 conflict and creates nothing")
    void case04_sameTokenDifferentCpuConflicts() throws Exception {
        String name = harness.uniqueName("retry");
        String id = harness.createOk(TOKEN_A, body(name, 2, 1024, "retry-1"));
        harness.awaitState(id, "RUNNING");

        Reply reply = harness.create(TOKEN_A, body(name, 4, 1024, "retry-1"));
        assertConflict(reply);
        assertThat(harness.recordsForAccount(ACCOUNT_A)).extracting(Instance::id).containsExactly(id);
        assertThat(harness.recordsNamed(name).getFirst().cpu()).isEqualTo(2);
        harness.assertBackendCountsStay(1, 1);
    }

    @Test
    @DisplayName("5: same token with a different name is a 409 conflict and creates nothing")
    void case05_sameTokenDifferentNameConflicts() throws Exception {
        String name = harness.uniqueName("retry");
        String renamed = harness.uniqueName("renamed");
        String id = harness.createOk(TOKEN_A, body(name, 2, 1024, "retry-1"));
        harness.awaitState(id, "RUNNING");

        Reply reply = harness.create(TOKEN_A, body(renamed, 2, 1024, "retry-1"));
        assertConflict(reply);
        assertThat(harness.recordsNamed(renamed)).isEmpty();
        assertThat(harness.recordsForAccount(ACCOUNT_A)).extracting(Instance::id).containsExactly(id);

        Reply memory = harness.create(TOKEN_A, body(name, 2, 2048, "retry-1"));
        assertConflict(memory);
        assertThat(harness.recordsForAccount(ACCOUNT_A)).extracting(Instance::id).containsExactly(id);
        harness.assertBackendCountsStay(1, 1);
    }

    @Test
    @DisplayName("6: tokens are scoped to the caller's account")
    void case06_sameTokenFromAnotherAccountCreatesItsOwnInstance() throws Exception {
        String idA = harness.createOk(TOKEN_A, body(harness.uniqueName("alpha"), 2, 1024, "retry-1"));
        Reply reply = harness.create(TOKEN_B, body(harness.uniqueName("beta"), 2, 1024, "retry-1"));
        assertThat(reply.status()).as(reply.toString()).isEqualTo(200);
        String idB = reply.json().path("id").asText();
        assertThat(idB).startsWith("i-").isNotEqualTo(idA);
        assertThat(harness.recordsForAccount(ACCOUNT_A)).extracting(Instance::id).containsExactly(idA);
        assertThat(harness.recordsForAccount(ACCOUNT_B)).extracting(Instance::id).containsExactly(idB);
        harness.awaitBackendCounts(2, 2);
    }

    @Test
    @DisplayName("7: tokens compare exactly, so a different case is a different token")
    void case07_tokenComparisonIsCaseSensitive() throws Exception {
        String first = harness.createOk(TOKEN_A, body(harness.uniqueName("lower"), 2, 1024, "retry-1"));
        Reply reply = harness.create(TOKEN_A, body(harness.uniqueName("upper"), 2, 1024, "Retry-1"));
        assertThat(reply.status()).as(reply.toString()).isEqualTo(200);
        assertThat(reply.json().path("id").asText()).startsWith("i-").isNotEqualTo(first);
        assertThat(harness.recordsForAccount(ACCOUNT_A)).hasSize(2);
    }

    @Test
    @DisplayName("8: an empty clientToken is rejected")
    void case08_emptyTokenIsInvalid() throws Exception {
        assertInvalidToken("\"\"");
    }

    @Test
    @DisplayName("9: a clientToken with surrounding whitespace is rejected, not trimmed")
    void case09_whitespaceTokenIsInvalid() throws Exception {
        assertInvalidToken("\" retry-1\"");
    }

    @Test
    @DisplayName("10: a 65-character clientToken is rejected")
    void case10_tooLongTokenIsInvalid() throws Exception {
        assertInvalidToken("\"" + "a".repeat(65) + "\"");
    }

    @Test
    @DisplayName("11: a 64-character clientToken is accepted")
    void case11_maximumLengthTokenIsValid() throws Exception {
        String token = "A-z_9".repeat(12) + "abcd";
        assertThat(token).hasSize(64);
        Reply reply = harness.create(TOKEN_A, body(harness.uniqueName("long"), 2, 1024, token));
        assertThat(reply.status()).as(reply.toString()).isEqualTo(200);
        assertThat(reply.json().path("id").asText()).startsWith("i-");
    }

    @Test
    @DisplayName("12: a clientToken with characters outside A-Z a-z 0-9 _ - is rejected")
    void case12_otherCharactersAreInvalid() throws Exception {
        assertInvalidToken("\"a.b\"");
    }

    @Test
    @DisplayName("13: a non-string clientToken is rejected")
    void case13_nonStringTokenIsInvalid() throws Exception {
        assertInvalidToken("7");
    }

    @Test
    @DisplayName("14: after the holding instance is deleted the token creates a new instance")
    void case14_deletionReleasesTheToken() throws Exception {
        String name = harness.uniqueName("retry");
        String request = body(name, 2, 1024, "retry-1");
        String first = harness.createOk(TOKEN_A, request);
        harness.awaitState(first, "RUNNING");

        Reply deleted = harness.send(TOKEN_A, "POST", "/instances/delete",
                "{\"instanceId\":\"" + first + "\"}");
        assertThat(deleted.status()).as(deleted.toString()).isEqualTo(200);
        assertThat(harness.recordsForAccount(ACCOUNT_A)).isEmpty();

        Reply again = harness.create(TOKEN_A, request);
        assertThat(again.status()).as(again.toString()).isEqualTo(200);
        assertThat(again.json().path("id").asText()).startsWith("i-").isNotEqualTo(first);
        assertThat(harness.recordsForAccount(ACCOUNT_A)).extracting(Instance::id)
                .containsExactly(again.json().path("id").asText());
        harness.awaitBackendCounts(2, 2);
    }

    @Test
    @DisplayName("15: a different token with a name already in use is still a 409")
    void case15_differentTokenWithUsedNameConflictsAsToday() throws Exception {
        String name = harness.uniqueName("taken");
        String id = harness.createOk(TOKEN_A, body(name, 2, 1024, "retry-1"));
        harness.awaitState(id, "RUNNING");

        Reply reply = harness.create(TOKEN_A, body(name, 2, 1024, "retry-2"));
        assertThat(reply.status()).as(reply.toString()).isEqualTo(409);
        assertThat(reply.json().path("message").asText()).isNotEqualTo(CONFLICT_MESSAGE);
        assertThat(harness.recordsNamed(name)).extracting(Instance::id).containsExactly(id);
        harness.assertBackendCountsStay(1, 1);
    }

    private void assertInvalidToken(String tokenJson) throws Exception {
        String name = harness.uniqueName("invalid");
        Reply reply = harness.create(TOKEN_A, """
                {"name":"%s","cpu":2,"memory":1024,"clientToken":%s}
                """.formatted(name, tokenJson));
        assertThat(reply.status()).as(reply.toString()).isEqualTo(400);
        assertThat(reply.json().path("message").isTextual()).as(reply.toString()).isTrue();
        assertThat(reply.json().path("fields").isArray()).as(reply.toString()).isTrue();
        List<String> violations = fieldViolations(reply.json());
        assertThat(violations).as(reply.toString()).containsExactly("clientToken/invalid_format");
        assertThat(harness.recordsForAccount(ACCOUNT_A)).isEmpty();
        harness.assertBackendCountsStay(0, 0);
    }

    private static List<String> fieldViolations(JsonNode error) {
        return error.path("fields").valueStream()
                .map(field -> field.path("field").asText() + "/" + field.path("code").asText())
                .toList();
    }

    private static void assertConflict(Reply reply) {
        assertThat(reply.status()).as(reply.toString()).isEqualTo(409);
        assertThat(reply.json().path("message").asText()).isEqualTo(CONFLICT_MESSAGE);
    }

    static String body(String name, int cpu, int memory, String clientToken) {
        String token = clientToken == null ? "" : ",\"clientToken\":\"" + clientToken + "\"";
        return "{\"name\":\"" + name + "\",\"cpu\":" + cpu + ",\"memory\":" + memory + token + "}";
    }

    record Reply(int status, String body) {
        JsonNode json() {
            try {
                return JSON.readTree(body);
            } catch (Exception error) {
                throw new AssertionError("Response is not JSON: " + this, error);
            }
        }
    }

    /** Compute backend fake: every operation succeeds immediately and create/start are counted. */
    static final class CountingComputeBackend implements ComputeBackend {
        private final AtomicInteger creates = new AtomicInteger();
        private final AtomicInteger starts = new AtomicInteger();

        int creates() {
            return creates.get();
        }

        int starts() {
            return starts.get();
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
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> stop(Instance instance) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> delete(Instance instance) {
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

    /**
     * One instance HTTP service over a fresh DynamoDB Local table. Two bearer tokens map to two
     * accounts; authorization allows everything so the tests isolate create semantics.
     */
    static final class Harness implements AutoCloseable {
        private final String tableName = "LabIdempotentCreate-" + UUID.randomUUID();
        private final String runId = UUID.randomUUID().toString().substring(0, 8);
        private final DynamoDbAsyncClient client;
        private final DynamoDbInstanceStore store;
        private final CountingComputeBackend backend = new CountingComputeBackend();
        private final InstanceServiceImpl service;
        private final Javalin app;
        private final HttpClient http = HttpClient.newHttpClient();

        private Harness() {
            client = DynamoDbAsyncClient.builder()
                    .endpointOverride(URI.create("http://localhost:8000"))
                    .region(Region.US_EAST_1)
                    .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("dummy", "dummy")))
                    .build();
            store = new DynamoDbInstanceStore(client, tableName);
            store.initialize().join();

            AuthService authService = Mockito.mock(AuthService.class);
            Map<String, String> accounts = Map.of(TOKEN_A, ACCOUNT_A, TOKEN_B, ACCOUNT_B);
            Mockito.when(authService.authenticate(Mockito.any(AuthenticateRequest.class))).thenAnswer(call -> {
                String account = accounts.get(((AuthenticateRequest) call.getArgument(0)).bearerToken());
                if (account == null) {
                    throw new UnauthorizedException("Invalid credentials");
                }
                return new AuthenticatedSession(account, "u-" + account, Session.SubjectType.USER);
            });
            AuthorizationService authorization = Mockito.mock(AuthorizationService.class);
            Mockito.when(authorization.evaluate(Mockito.any(AuthenticatedSession.class), Mockito.anyString(),
                    Mockito.any())).thenReturn(new AuthorizationDecision(AuthorizationDecision.Outcome.ALLOW,
                    AuthorizationDecision.Reason.POLICY_ALLOW, List.of()));

            service = new InstanceServiceImpl(Clock.systemUTC(), backend, new SimpleEventBus(Runnable::run), store, authorization);
            service.initialize();

            InstanceWebServiceComponent component = Mockito.mock(InstanceWebServiceComponent.class);
            Mockito.when(component.rootHandler()).thenReturn(new RootHandler());
            Mockito.when(component.instanceHandlers()).thenReturn(new InstanceHandlers(service));
            Mockito.when(component.authenticateHandler()).thenReturn(new AuthenticateHandler(authService));
            Mockito.when(component.disableJmDNS()).thenReturn(Boolean.TRUE);
            Mockito.when(component.exceptionMapper()).thenReturn(new MiniCloudExceptionMapper());
            app = new InstanceWebService(component).create();
            app.start(0);
        }

        static Harness start() {
            return new Harness();
        }

        DynamoDbInstanceStore store() {
            return store;
        }

        CountingComputeBackend backend() {
            return backend;
        }

        String uniqueName(String prefix) {
            return "lab-" + prefix + "-" + runId + "-" + UUID.randomUUID().toString().substring(0, 8);
        }

        Reply create(String bearer, String json) throws Exception {
            return send(bearer, "POST", "/instances", json);
        }

        String createOk(String bearer, String json) throws Exception {
            Reply reply = create(bearer, json);
            assertThat(reply.status()).as(reply.toString()).isEqualTo(200);
            return reply.json().path("id").asText();
        }

        Reply send(String bearer, String method, String path, String json) throws Exception {
            HttpResponse<String> response = http.send(request(bearer, method, path, json),
                    HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        }

        private HttpRequest request(String bearer, String method, String path, String json) {
            return HttpRequest.newBuilder(URI.create("http://localhost:" + app.port() + path))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + bearer)
                    .method(method, HttpRequest.BodyPublishers.ofString(json))
                    .timeout(Duration.ofSeconds(30))
                    .build();
        }

        List<Instance> records() {
            return store.list().join();
        }

        List<Instance> recordsNamed(String name) {
            return records().stream().filter(instance -> name.equals(instance.name())).toList();
        }

        List<Instance> recordsForAccount(String accountId) {
            return records().stream().filter(instance -> accountId.equals(instance.accountId())).toList();
        }

        Map<String, AttributeValue> rawItem(String id) {
            return client.getItem(request -> request.tableName(tableName).consistentRead(true)
                    .key(Map.of("id", AttributeValue.fromS(id)))).join().item();
        }

        void awaitState(String id, String state) {
            Function<String, String> current = instanceId -> store.get(instanceId, true).join()
                    .map(instance -> String.valueOf(instance.state())).orElse("ABSENT");
            Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> state.equals(current.apply(id)));
        }

        void awaitBackendCounts(int creates, int starts) {
            Awaitility.await().atMost(Duration.ofSeconds(10))
                    .until(() -> backend.creates() == creates && backend.starts() == starts);
            assertBackendCountsStay(creates, starts);
        }

        void assertBackendCountsStay(int creates, int starts) {
            Awaitility.await().during(Duration.ofMillis(300)).atMost(Duration.ofSeconds(2))
                    .until(() -> backend.creates() == creates && backend.starts() == starts);
            assertThat(backend.creates()).as("backend create calls").isEqualTo(creates);
            assertThat(backend.starts()).as("backend start calls").isEqualTo(starts);
        }

        @Override
        public void close() {
            try {
                app.stop();
                service.close();
            } finally {
                try {
                    client.deleteTable(request -> request.tableName(tableName)).join();
                } finally {
                    client.close();
                }
            }
        }
    }
}
