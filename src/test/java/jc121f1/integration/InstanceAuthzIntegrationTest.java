package jc121f1.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import jc121f1.dagger.AuthorizationCatalogModule;
import jc121f1.dagger.instance.InstanceWebServiceComponent;
import jc121f1.model.auth.AuthenticateRequest;
import jc121f1.model.auth.dao.Account;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Credential;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.auth.dao.User;
import jc121f1.model.authz.Policy;
import jc121f1.model.authz.PolicyDocument;
import jc121f1.model.authz.PrincipalReference;
import jc121f1.model.instance.InstanceDiagnostics;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.api.request.StartInstanceRequest;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.auth.AuthService;
import jc121f1.services.auth.store.AccountStore;
import jc121f1.services.auth.store.CredentialStore;
import jc121f1.services.auth.store.UserStore;
import jc121f1.services.authz.AuthorizationRules;
import jc121f1.services.authz.AuthorizationServiceImpl;
import jc121f1.services.authz.PolicyValidator;
import jc121f1.services.authz.audit.AuditedAuthorizationService;
import jc121f1.services.authz.audit.AuthorizationAudit;
import jc121f1.services.authz.audit.AuthorizationAuditEvent;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.authz.exceptions.AuthorizationStoreException;
import jc121f1.services.authz.store.PolicyStore;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.DiagnosticsReader;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.exceptions.UnauthorizedException;
import jc121f1.services.instance.store.InstanceStore;
import jc121f1.wbs.exceptions.MiniCloudExceptionMapper;
import jc121f1.wbs.handlers.RootHandler;
import jc121f1.wbs.handlers.auth.AuthenticateHandler;
import jc121f1.wbs.handlers.instance.InstanceHandlers;
import jc121f1.wbs.services.InstanceWebService;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

class InstanceAuthzIntegrationTest {
    private static final String ACCOUNT = "a-1";
    private static final AuthenticatedSession MEMBER = new AuthenticatedSession(ACCOUNT, "u-member", Session.SubjectType.USER);
    private static final Instance FIRST = instance("i-1", "first", ACCOUNT);
    private static final Instance SECOND = instance("i-2", "second", ACCOUNT);
    private static final Instance FOREIGN = instance("i-3", "foreign", "a-2");

    private final AccountStore accounts = Mockito.mock(AccountStore.class);
    private final UserStore users = Mockito.mock(UserStore.class);
    private final CredentialStore credentials = Mockito.mock(CredentialStore.class);
    private final PolicyStore policies = Mockito.mock(PolicyStore.class);
    private final InstanceStore instances = Mockito.mock(InstanceStore.class);
    private final ComputeBackend backend = Mockito.mock(ComputeBackend.class,
            Mockito.withSettings().extraInterfaces(DiagnosticsReader.class));
    private final Map<PrincipalReference, List<Policy>> attachments = new ConcurrentHashMap<>();
    private final List<AuthorizationAuditEvent> auditEvents = new CopyOnWriteArrayList<>();
    private final AtomicReference<Credential> credential = new AtomicReference<>(Credential.builder()
            .credentialId("cre-1").accountId(ACCOUNT).createdByUserId("u-member").build());
    private InstanceServiceImpl service;
    private Javalin app;
    private HttpClient client;

    @BeforeEach
    void setup() {
        Mockito.when(accounts.get(ACCOUNT, true)).thenReturn(found(Account.builder().accountId(ACCOUNT)
                .ownerId("u-owner").status(Account.AccountStatus.ACTIVE).build()));
        for (String id : List.of("u-owner", "u-member")) {
            Mockito.when(users.get(id, true)).thenReturn(found(User.builder().userId(id).accountId(ACCOUNT).build()));
        }
        Mockito.when(credentials.get("cre-1", true)).thenAnswer(call -> found(credential.get()));
        Mockito.when(policies.listAttached(Mockito.any())).thenAnswer(call ->
                CompletableFuture.completedFuture(attachments.getOrDefault(call.getArgument(0), List.of())));
        Mockito.when(instances.list()).thenReturn(CompletableFuture.completedFuture(List.of()));
        for (Instance instance : List.of(FIRST, SECOND, FOREIGN)) {
            Mockito.when(instances.get(instance.id())).thenReturn(found(instance));
        }
        Mockito.when(instances.update(Mockito.any(), Mockito.any())).thenAnswer(call -> foundItem(call.getArgument(1)));
        Mockito.when(instances.create(Mockito.any())).thenAnswer(call -> foundItem(call.getArgument(0)));
        Mockito.when(instances.delete(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(backend.create(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(backend.start(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(backend.stop(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(backend.delete(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));

        var registry = AuthorizationCatalogModule.actionRegistry();
        var evaluator = new AuthorizationServiceImpl(accounts, users, credentials, policies, registry,
                new PolicyValidator(registry), new AuthorizationRules());
        var audited = new AuditedAuthorizationService(evaluator,
                new AuthorizationAudit(Clock.systemUTC(), auditEvents::add));
        service = new InstanceServiceImpl(Clock.systemUTC(), backend, Mockito.mock(EventBus.class), instances, audited);
        service.initialize();
        Mockito.when(instances.list()).thenReturn(CompletableFuture.completedFuture(List.of(FIRST, SECOND, FOREIGN)));

        AuthService auth = Mockito.mock(AuthService.class);
        Mockito.when(auth.authenticate(Mockito.any())).thenAnswer(call -> caller(call.getArgument(0)));
        InstanceWebServiceComponent component = Mockito.mock(InstanceWebServiceComponent.class);
        Mockito.when(component.disableJmDNS()).thenReturn(true);
        Mockito.when(component.exceptionMapper()).thenReturn(new MiniCloudExceptionMapper());
        Mockito.when(component.authenticateHandler()).thenReturn(new AuthenticateHandler(auth));
        Mockito.when(component.rootHandler()).thenReturn(new RootHandler());
        Mockito.when(component.instanceHandlers()).thenReturn(new InstanceHandlers(service));
        app = new InstanceWebService(component).create().start(0);
        client = HttpClient.newHttpClient();
        Mockito.clearInvocations(instances, backend);
    }

    @AfterEach
    void teardown() {
        client.close();
        app.stop();
    }

    @Test
    void v1CorrelatesErrorsWithoutTrustingCallerIdsOrChangingLegacyResponses() throws Exception {
        String path = "/v1/instances";
        var spoof = HttpRequest.newBuilder(URI.create("http://localhost:" + app.port() + path))
                .header("X-Request-ID", "synthetic-marker").GET().build();
        var denied = client.send(spoof, HttpResponse.BodyHandlers.ofString());
        checkError(denied, 401, false);
        var allowed = send("GET", path + "/" + FIRST.id(), "", "owner-token");
        Assertions.assertThat(allowed.statusCode()).isEqualTo(200);
        Assertions.assertThat(requestId(allowed)).isNotEqualTo(requestId(denied));
        checkError(send("GET", path + "/" + FIRST.id(), "", "member-token"), 403, false);
        checkError(send("POST", path, "{synthetic-marker", "owner-token"), 400, false);
        checkError(send("POST", path, "synthetic-marker", "owner-token", "text/plain"), 415, false);
        Mockito.when(instances.get("i-synthetic-marker")).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        checkError(send("GET", path + "/i-synthetic-marker", "", "owner-token"), 404, false);
        var legacy = send("GET", "/instances", "", null);
        Assertions.assertThat(legacy.statusCode()).isEqualTo(401);
        Assertions.assertThat(legacy.headers().firstValue("X-Request-ID")).isEmpty();
        Assertions.assertThat(legacy.body()).doesNotContain("requestId", "recovery", "outcomeUnknown");
    }

    @Test
    void v1PreservesHttpBodyRejectionsBeforeMutation() throws Exception {
        String large = " ".repeat(1_100_000);
        checkError(send("POST", "/v1/instances", large, "owner-token"), 413, false);
        checkError(send("DELETE", "/v1/instances/" + FIRST.id(), large, "owner-token"), 413, false);
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void v1DistinguishesUncertainWritesFromFailedReads() throws Exception {
        String path = "/v1/instances/" + FIRST.id();
        Mockito.when(instances.get(FIRST.id())).thenThrow(new IllegalStateException("synthetic-marker"));
        Mockito.when(instances.get(FIRST.id(), true)).thenThrow(new IllegalStateException("synthetic-marker"));
        var read = send("GET", path, "", "owner-token");
        checkError(read, 500, false);
        Assertions.assertThat(read.body()).contains("Retry the read");
        var write = send("POST", path + "/start", "", "owner-token");
        checkError(write, 500, true);
        Assertions.assertThat(write.body()).contains("Check instance state");
        Mockito.when(instances.getByClientToken(ACCOUNT, "synthetic-marker"))
                .thenThrow(new IllegalStateException("synthetic-marker"));
        var create = send("POST", "/v1/instances", """
                {"name":"demo","cpu":1,"memory":32,"clientToken":"synthetic-marker"}
                """, "owner-token");
        checkError(create, 500, true);
        Assertions.assertThat(create.body()).contains("original clientToken", "unchanged parameters");
        Mockito.verifyNoInteractions(backend);
    }

    private static String requestId(HttpResponse<String> response) {
        String id = response.headers().firstValue("X-Request-ID").orElseThrow();
        Assertions.assertThat(java.util.UUID.fromString(id).toString()).isEqualTo(id);
        return id;
    }

    private static void checkError(HttpResponse<String> response, int status, boolean unknown) throws Exception {
        Assertions.assertThat(response.statusCode()).isEqualTo(status);
        Assertions.assertThat(response.body()).doesNotContain("synthetic-marker");
        var error = new ObjectMapper().readTree(response.body());
        Assertions.assertThat(error.path("statusCode").asInt()).isEqualTo(status);
        Assertions.assertThat(error.path("message").asText()).isNotBlank();
        Assertions.assertThat(error.path("fields").isArray()).isTrue();
        Assertions.assertThat(error.path("requestId").asText()).isEqualTo(requestId(response));
        Assertions.assertThat(error.path("outcomeUnknown").isBoolean()).isTrue();
        Assertions.assertThat(error.path("outcomeUnknown").asBoolean()).isEqualTo(unknown);
        Assertions.assertThat(error.path("recovery").asText()).isNotBlank();
    }

    @Test
    void v1DescribeUsesOnlyThePathIdAndEnforcesStoredOwnership() throws Exception {
        String path = "/v1/instances/" + FIRST.id();
        Assertions.assertThat(send("GET", path, "", null).statusCode()).isEqualTo(401);
        Assertions.assertThat(send("GET", path, "", "member-token").statusCode()).isEqualTo(403);
        Assertions.assertThat(send("GET", "/v1/instances/" + FOREIGN.id(), "", "owner-token").statusCode())
                .isEqualTo(403);
        var described = send("GET", path, "", "owner-token");
        Assertions.assertThat(described.statusCode()).isEqualTo(200);
        var response = new ObjectMapper().readTree(described.body());
        Assertions.assertThat(response.path("id").asText()).isEqualTo(FIRST.id());
        Assertions.assertThat(response.propertyStream().map(java.util.Map.Entry::getKey).toList())
                .containsExactlyInAnyOrder("id", "name", "cpu", "memory", "state", "image", "imageDigest",
                        "command", "args", "env", "containerPort", "hostPort", "assignedHostPort", "hostAddress",
                        "readiness", "readinessReason");
        Assertions.assertThat(response.path("image").asText()).isEqualTo(Instance.LEGACY_IMAGE);
        Assertions.assertThat(response.path("imageDigest").isNull()).isTrue();

        Mockito.when(instances.get("i-missing")).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        Mockito.when(instances.getByName("i-missing")).thenReturn(found(FIRST));
        Assertions.assertThat(send("GET", "/v1/instances/i-missing", "", "owner-token").statusCode()).isEqualTo(404);
        var invalid = send("GET", "/v1/instances/first", "", "owner-token");
        Assertions.assertThat(invalid.statusCode()).isEqualTo(400);
        Assertions.assertThat(invalid.body()).contains("instanceId", "invalid_format");
        Mockito.verify(instances, Mockito.never()).getByName(Mockito.any());
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void v1PagesOnlyVisibleRowsInIdOrderAndResumesAfterDeletedCursor() throws Exception {
        String path = "/v1/instances?limit=1";
        Assertions.assertThat(send("GET", path, "", "member-token").statusCode()).isEqualTo(403);
        Instance denied = instance("i-0", "denied", ACCOUNT);
        attach("u-owner", Session.SubjectType.USER, policy("p-deny", PolicyDocument.Effect.DENY,
                "instance:Describe", resource(denied)));
        Mockito.when(instances.list()).thenReturn(CompletableFuture.completedFuture(
                List.of(denied, SECOND, FOREIGN, FIRST)));
        var page = send("GET", path, "", "owner-token");
        Assertions.assertThat(page.statusCode()).isEqualTo(200);
        var json = new ObjectMapper();
        Assertions.assertThat(json.readTree(page.body()).findValuesAsText("id")).containsExactly(FIRST.id());

        Mockito.when(instances.list()).thenReturn(CompletableFuture.completedFuture(List.of(SECOND, FOREIGN)));
        var next = send("GET", path + "&after=" + FIRST.id(), "", "owner-token");
        Assertions.assertThat(next.statusCode()).isEqualTo(200);
        Assertions.assertThat(json.readTree(next.body()).findValuesAsText("id")).containsExactly(SECOND.id());
        Assertions.assertThat(send("GET", path + "&after=" + SECOND.id(), "", "owner-token").body()).isEqualTo("[]");
    }

    @Test
    void v1LimitsTheDefaultPageWithoutTruncatingLegacyResults() throws Exception {
        List<Instance> rows = IntStream.rangeClosed(100, 200)
                .mapToObj(index -> instance("i-" + index, "name-" + index, ACCOUNT)).toList();
        Mockito.when(instances.list()).thenReturn(CompletableFuture.completedFuture(rows));
        var json = new ObjectMapper();
        var page = send("GET", "/v1/instances", "", "owner-token");
        Assertions.assertThat(page.statusCode()).isEqualTo(200);
        Assertions.assertThat(json.readTree(page.body()).findValuesAsText("id")).hasSize(100).endsWith("i-199");
        var legacy = send("GET", "/instances", "", "owner-token");
        Assertions.assertThat(legacy.statusCode()).isEqualTo(200);
        Assertions.assertThat(json.readTree(legacy.body()).findValuesAsText("id")).hasSize(101).endsWith("i-200");
    }

    @Test
    void v1RejectsInvalidAndRepeatedPagingParametersBeforeListing() throws Exception {
        for (String query : List.of("limit=0", "limit=101", "limit=abc", "limit=1&limit=2",
                "limit=99999999999999", "after=", "after=bad-value", "after=i-1&after=i-2")) {
            var response = send("GET", "/v1/instances?" + query, "", "owner-token");
            Assertions.assertThat(response.statusCode()).as(query).isEqualTo(400);
            Assertions.assertThat(response.body()).contains("fields", query.split("=")[0], "invalid_format")
                    .doesNotContain("bad-value");
        }
        Mockito.verify(instances, Mockito.never()).list();
    }

    @Test
    void v1CreateSharesTokenAndOwnershipWithLegacyCreate() throws Exception {
        String body = """
                {"name":"new","cpu":1,"memory":1,"clientToken":"retry-1","accountId":"a-spoofed"}
                """;
        AtomicReference<Instance> stored = new AtomicReference<>();
        Mockito.when(instances.getByClientToken(ACCOUNT, "retry-1")).thenAnswer(call ->
                CompletableFuture.completedFuture(Optional.ofNullable(stored.get())));
        Mockito.when(instances.create(Mockito.any())).thenAnswer(call -> {
            stored.set(call.getArgument(0));
            return foundItem(stored.get());
        });
        var created = send("POST", "/v1/instances", body, "owner-token");
        Assertions.assertThat(created.statusCode()).isEqualTo(200);
        Assertions.assertThat(stored.get().accountId()).isEqualTo(ACCOUNT);
        Assertions.assertThat(created.body()).contains(stored.get().id()).doesNotContain("retry-1", "accountId");
        var replay = send("POST", "/instances", body, "owner-token");
        Assertions.assertThat(replay.statusCode()).isEqualTo(200);
        Assertions.assertThat(replay.body()).contains(stored.get().id());
        Mockito.verify(instances).create(Mockito.any());
        Mockito.verify(backend).create(Mockito.any());
        Mockito.verify(backend).start(Mockito.any());
    }

    @Test
    void v1CreatePreservesAuthorizationAndFieldValidation() throws Exception {
        String path = "/v1/instances";
        Assertions.assertThat(send("POST", path, "{", null).statusCode()).isEqualTo(401);
        Assertions.assertThat(send("POST", path, createBody(ACCOUNT), "member-token").statusCode()).isEqualTo(403);
        var invalid = send("POST", path, """
                {"name":"","cpu":0,"memory":1,"clientToken":"private value"}
                """, "owner-token");
        Assertions.assertThat(invalid.statusCode()).isEqualTo(400);
        Assertions.assertThat(invalid.body()).contains("name", "required", "cpu", "must_be_positive",
                "clientToken", "invalid_format").doesNotContain("private value");
        for (String mediaType : List.of("text/plain", "application/json-invalid")) {
            var unsupported = send("POST", path, createBody(ACCOUNT), "owner-token", mediaType);
            Assertions.assertThat(unsupported.statusCode()).isEqualTo(415);
            Assertions.assertThat(unsupported.body()).contains("HTTP request rejected").doesNotContain(ACCOUNT);
        }
        var malformed = send("POST", path, "{", "owner-token");
        Assertions.assertThat(malformed.statusCode()).isEqualTo(400);
        Assertions.assertThat(malformed.body()).contains("request", "invalid_format");
        Mockito.verify(instances, Mockito.never()).create(Mockito.any());
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void authenticationOwnerAccessAndStoredCrossAccountOwnership() throws Exception {
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), null).statusCode()).isEqualTo(401);
        Assertions.assertThat(send("POST", "/instances", createBody("a-spoofed"), "owner-token").statusCode())
                .isEqualTo(200);
        Mockito.verify(instances).create(Mockito.argThat(instance -> ACCOUNT.equals(instance.accountId())));
        Assertions.assertThat(send("POST", "/instances/describe", idBody(FIRST), "owner-token").statusCode())
                .isEqualTo(200);
        Assertions.assertThat(send("POST", "/instances/describe", idBody(FOREIGN), "owner-token").statusCode())
                .isEqualTo(403);
        Assertions.assertThat(send("POST", "/instances/start", idBody(FOREIGN), "owner-token").statusCode())
                .isEqualTo(403);
        Mockito.verify(backend, Mockito.never()).start(Mockito.argThat(instance ->
                FOREIGN.id().equals(instance.id())));
        Assertions.assertThat(auditEvents).anyMatch(event -> event.action().equals("instance:Describe")
                && event.outcome() == AuthorizationAuditEvent.Outcome.DENY);
    }

    @Test
    void memberWithoutGrantsCannotReadOrMutateInstances() throws Exception {
        for (String path : List.of("/instances/describe", "/instances/start",
                "/instances/stop", "/instances/delete")) {
            Assertions.assertThat(send("POST", path, idBody(FIRST), "member-token").statusCode())
                    .as(path).isEqualTo(403);
        }
        Assertions.assertThat(send("POST", "/instances", createBody(ACCOUNT), "member-token").statusCode())
                .isEqualTo(403);
        Assertions.assertThat(send("GET", "/instances", "", "member-token").statusCode())
                .isEqualTo(403);
        Mockito.verify(instances, Mockito.never()).create(Mockito.any());
        Mockito.verify(instances, Mockito.never()).update(Mockito.any(), Mockito.any());
        Mockito.verify(instances, Mockito.never()).delete(Mockito.any());
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void v1LifecycleUsesOnlyThePathIdAndNeverReturnsInstanceConfiguration() throws Exception {
        String path = "/v1/instances/" + FIRST.id();
        Mockito.when(instances.get(FIRST.id(), true)).thenReturn(found(FIRST));
        var started = send("POST", path + "/start", "", "owner-token");
        Assertions.assertThat(started.statusCode()).isEqualTo(202);
        Assertions.assertThat(started.body()).isEmpty();
        Mockito.verify(backend).start(Mockito.any());
        Mockito.when(instances.get(FIRST.id(), true)).thenReturn(found(FIRST.toBuilder()
                .state(InstanceState.RUNNING).build()));
        var stopped = send("POST", path + "/stop", "", "owner-token");
        Assertions.assertThat(stopped.statusCode()).isEqualTo(202);
        Assertions.assertThat(stopped.body()).isEmpty();
        Mockito.verify(backend).stop(Mockito.any());
        var deleted = send("DELETE", path, "", "owner-token");
        Assertions.assertThat(deleted.statusCode()).isEqualTo(204);
        Assertions.assertThat(deleted.body()).isEmpty();
        Assertions.assertThat(List.of(requestId(started), requestId(stopped), requestId(deleted)))
                .doesNotHaveDuplicates();
        Mockito.verify(backend).delete(Mockito.any());
        Mockito.verify(instances).delete(Mockito.any());
        Mockito.verify(instances, Mockito.never()).getByName(Mockito.anyString());
    }

    @Test
    void v1DiagnosticsNeedTheirOwnGrantAndValidBounds() throws Exception {
        DiagnosticsReader reader = (DiagnosticsReader) backend;
        for (Instance row : List.of(FIRST, FOREIGN)) {
            Mockito.when(instances.get(row.id(), true)).thenReturn(found(row));
        }
        Mockito.when(reader.readDiagnostics(Mockito.any(), Mockito.anyInt(), Mockito.any())).thenReturn(
                InstanceDiagnostics.withLogs(FIRST.id(), InstanceDiagnostics.Outcome.EXITED, 17, false,
                        List.of(new InstanceDiagnostics.LogEntry("2026-12-30T10:00:01Z", "stderr", "log-marker"))));
        String path = "/v1/instances/" + FIRST.id() + "/diagnostics";
        checkError(send("GET", path, "", null), 401, false);
        attach("u-member", Session.SubjectType.USER, policy("p-describe", PolicyDocument.Effect.ALLOW,
                "instance:Describe", resource(FIRST)));
        var denied = send("GET", path, "", "member-token");
        checkError(denied, 403, false);
        // A random request UUID can contain "17". Require the entire public denial envelope instead.
        var mapper = new ObjectMapper();
        var expected = mapper.createObjectNode().put("statusCode", 403).put("message", "Access denied")
                .put("requestId", java.util.UUID.fromString(requestId(denied)).toString())
                .put("outcomeUnknown", false).put("recovery", "Check permissions with the account owner.");
        expected.putArray("fields");
        Assertions.assertThat(mapper.readTree(denied.body())).isEqualTo(expected);
        checkError(send("GET", "/v1/instances/" + FOREIGN.id() + "/diagnostics", "", "owner-token"), 403, false);
        for (String query : List.of("tail=0", "tail=1001", "tail=x", "tail=1&tail=2", "since=yesterday",
                "since=1969-12-31T23:59:59Z", "since=2100-01-01T00:00:00Z")) {
            checkError(send("GET", path + "?" + query, "", "owner-token"), 400, false);
        }
        Mockito.verifyNoInteractions(backend);

        attach("u-member", Session.SubjectType.USER, policy("p-logs", PolicyDocument.Effect.ALLOW,
                "instance:ReadLogs", resource(FIRST)));
        var allowed = send("GET", path + "?tail=5&since=2026-12-30T10:00:00.5Z", "", "member-token");
        Assertions.assertThat(allowed.statusCode()).isEqualTo(200);
        Assertions.assertThat(requestId(allowed)).isNotBlank();
        Assertions.assertThat(allowed.headers().firstValue("Cache-Control")).contains("no-store");
        var body = new ObjectMapper().readTree(allowed.body());
        Assertions.assertThat(body.path("outcome").asText()).isEqualTo("EXITED");
        Assertions.assertThat(body.path("exitCode").asInt()).isEqualTo(17);
        Assertions.assertThat(body.path("entries").path(0).path("message").asText()).isEqualTo("log-marker");
        Mockito.verify(reader).readDiagnostics(FIRST, 5, Instant.parse("2026-12-30T10:00:00.5Z"));
        checkError(send("GET", "/v1/instances/" + FIRST.id(), "", "member-token"), 403, false);
        Assertions.assertThat(send("GET", path, "", "owner-token").statusCode()).isEqualTo(200);
        Mockito.verify(reader).readDiagnostics(FIRST, 100, null);

        Mockito.when(reader.readDiagnostics(Mockito.any(), Mockito.anyInt(), Mockito.any()))
                .thenThrow(new IllegalStateException("synthetic-marker"));
        checkError(send("GET", path, "", "owner-token"), 500, false);
    }

    @Test
    void v1NeverFallsBackToAnIdShapedNameOrAcceptsConflictingTargets() throws Exception {
        String missing = "i-missing";
        Mockito.when(instances.get(missing, true)).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        Mockito.when(instances.getByName(missing)).thenReturn(found(FIRST.toBuilder().name(missing).build()));
        for (String suffix : List.of("/start", "/stop", "")) {
            String method = suffix.isEmpty() ? "DELETE" : "POST";
            String path = "/v1/instances/" + missing + suffix;
            Assertions.assertThat(send(method, path, "", "owner-token").statusCode()).isEqualTo(404);
            Assertions.assertThat(send(method, path, idBody(FIRST), "owner-token").statusCode()).isEqualTo(400);
            Assertions.assertThat(send(method, path + "?name=first", "", "owner-token").statusCode()).isEqualTo(400);
            var invalid = send(method, "/v1/instances/first" + suffix, "", "owner-token");
            Assertions.assertThat(invalid.statusCode()).isEqualTo(400);
            Assertions.assertThat(invalid.body()).contains("instanceId");
        }
        Mockito.verify(instances, Mockito.never()).getByName(Mockito.anyString());
        Mockito.verify(instances, Mockito.never()).update(Mockito.any(), Mockito.any());
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void v1EnforcesActionAndOwnershipBeforeCheckingState() throws Exception {
        Mockito.when(instances.get(FIRST.id(), true)).thenReturn(found(FIRST));
        Mockito.when(instances.get(FOREIGN.id(), true)).thenReturn(found(FOREIGN));
        String path = "/v1/instances/" + FIRST.id();
        for (String suffix : List.of("/start", "/stop", "")) {
            String method = suffix.isEmpty() ? "DELETE" : "POST";
            Assertions.assertThat(send(method, path + suffix, "", null).statusCode()).isEqualTo(401);
            Assertions.assertThat(send(method, path + suffix, "", "member-token").statusCode()).isEqualTo(403);
            Assertions.assertThat(send(method, "/v1/instances/" + FOREIGN.id() + suffix, "", "owner-token")
                    .statusCode()).isEqualTo(403);
        }
        Assertions.assertThat(send("POST", path + "/stop", "", "owner-token").statusCode()).isEqualTo(409);
        Mockito.verifyNoInteractions(backend);
        attach("u-member", Session.SubjectType.USER, policy("p-start", PolicyDocument.Effect.ALLOW,
                "instance:Start", resource(FIRST)));
        var response = send("POST", path + "/start", "", "member-token");
        Assertions.assertThat(response.statusCode()).isEqualTo(202);
        Assertions.assertThat(response.body()).isEmpty();
        Assertions.assertThat(send("GET", path, "", "member-token").statusCode()).isEqualTo(403);
        attachments.clear();
        Assertions.assertThat(send("POST", path + "/start", "", "member-token").statusCode()).isEqualTo(403);
        Mockito.verify(backend).start(Mockito.any());
    }

    @Test
    void actionOnlyConflictsDoNotDiscloseLifecycleState() throws Exception {
        var busy = FIRST.toBuilder().state(InstanceState.STOPPING).build();
        Mockito.when(instances.get(FIRST.id(), true)).thenReturn(found(busy));
        String path = "/v1/instances/" + FIRST.id();
        for (String action : List.of("Start", "Stop", "Delete")) {
            attach("u-member", Session.SubjectType.USER, policy("p-allow", PolicyDocument.Effect.ALLOW,
                    "instance:" + action, resource(FIRST)));
            Assertions.assertThat(send("GET", path, "", "member-token").statusCode()).isEqualTo(403);
            boolean delete = action.equals("Delete");
            String endpoint = delete ? path : path + "/" + action.toLowerCase(java.util.Locale.ROOT);
            var response = send(delete ? "DELETE" : "POST", endpoint, "", "member-token");
            checkError(response, 409, false);
            Assertions.assertThat(response.body()).contains("Instance operation conflicts")
                    .doesNotContain("STOPPING", FIRST.id(), FIRST.name());
        }
        Mockito.when(instances.get(FIRST.id())).thenReturn(found(busy));
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "owner-token").body())
                .contains("STOPPING");
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void ownerCanUseEveryInstanceOperation() throws Exception {
        var listed = send("GET", "/instances", "", "owner-token");
        Assertions.assertThat(listed.statusCode()).isEqualTo(200);
        Assertions.assertThat(listed.body()).contains(FIRST.id(), SECOND.id()).doesNotContain(FOREIGN.id());
        Assertions.assertThat(send("POST", "/instances/describe", idBody(FIRST), "owner-token").statusCode())
                .isEqualTo(200);
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "owner-token").statusCode())
                .isEqualTo(200);
        Instance running = FIRST.toBuilder().state(InstanceState.RUNNING).build();
        Mockito.when(instances.get(FIRST.id())).thenReturn(found(running));
        Assertions.assertThat(send("POST", "/instances/stop", idBody(FIRST), "owner-token").statusCode())
                .isEqualTo(200);
        Assertions.assertThat(send("POST", "/instances/delete", idBody(FIRST), "owner-token").statusCode())
                .isEqualTo(200);
        Mockito.verify(backend).stop(Mockito.any());
        Mockito.verify(backend).delete(Mockito.any());
        Mockito.verify(instances).delete(Mockito.any());
    }

    @Test
    void lifecycleReservationsReturnConflictWithoutReachingBackend() throws Exception {
        for (InstanceState state : List.of(InstanceState.STARTING, InstanceState.STOPPING)) {
            Mockito.when(instances.get(FIRST.id())).thenReturn(found(FIRST.toBuilder().state(state).build()));
            Assertions.assertThat(send("POST", "/instances/delete", idBody(FIRST), "owner-token").statusCode())
                    .as("delete while %s", state).isEqualTo(409);
        }

        Mockito.when(instances.get(FIRST.id()))
                .thenReturn(found(FIRST.toBuilder().state(InstanceState.DELETING).build()));
        for (String path : List.of("/instances/start", "/instances/stop")) {
            Assertions.assertThat(send("POST", path, idBody(FIRST), "owner-token").statusCode())
                    .as(path).isEqualTo(409);
            Assertions.assertThat(send("POST", path, idBody(FIRST), "member-token").statusCode())
                    .as("authorization before lifecycle validation: %s", path).isEqualTo(403);
        }
        Mockito.verify(instances, Mockito.never()).update(Mockito.any(), Mockito.any());
        Mockito.verify(instances, Mockito.never()).delete(Mockito.any());
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void foreignAndUnownedRowsCannotBeAccessedByIdOrName() throws Exception {
        Mockito.when(instances.getByName(FOREIGN.name())).thenReturn(found(FOREIGN));
        for (String path : List.of("/instances/describe", "/instances/start",
                "/instances/stop", "/instances/delete")) {
            Assertions.assertThat(send("POST", path, idBody(FOREIGN), "owner-token").statusCode())
                    .as(path).isEqualTo(403);
        }
        Assertions.assertThat(send("POST", "/instances/describe",
                "{\"name\":\"" + FOREIGN.name() + "\"}", "owner-token").statusCode()).isEqualTo(403);
        Instance legacy = instance("i-legacy", "legacy", null);
        Mockito.when(instances.get(legacy.id())).thenReturn(found(legacy));
        Assertions.assertThat(send("POST", "/instances/describe", idBody(legacy), "owner-token").statusCode())
                .isEqualTo(403);
        Mockito.when(instances.list()).thenReturn(CompletableFuture.completedFuture(List.of(FIRST, legacy)));
        Assertions.assertThat(send("GET", "/instances", "", "owner-token").body())
                .contains(FIRST.id()).doesNotContain(legacy.id());
        Mockito.verify(instances, Mockito.never()).update(Mockito.any(), Mockito.any());
        Mockito.verify(instances, Mockito.never()).delete(Mockito.any());
        Mockito.verifyNoInteractions(backend);
    }

    @Test
    void explicitDescribeDenyAlsoRemovesInstanceFromOwnerList() throws Exception {
        attach("u-owner", Session.SubjectType.USER, policy("p-owner-deny", PolicyDocument.Effect.DENY,
                "instance:Describe", resource(FIRST)));
        Assertions.assertThat(send("POST", "/instances/describe", idBody(FIRST), "owner-token").statusCode())
                .isEqualTo(403);
        var listed = send("GET", "/instances", "", "owner-token");
        Assertions.assertThat(listed.statusCode()).isEqualTo(200);
        Assertions.assertThat(listed.body()).contains(SECOND.id()).doesNotContain(FIRST.id(), FOREIGN.id());
    }

    @Test
    void policyChangesAffectServiceCallsWithoutRestart() throws Exception {
        Assertions.assertThatThrownBy(() -> service.start(MEMBER,
                StartInstanceRequest.builder().instanceId(FIRST.id()).build()))
                .isInstanceOf(AuthorizationDeniedException.class);
        Mockito.verify(backend, Mockito.never()).start(Mockito.any());

        attach("u-member", Session.SubjectType.USER, policy("p-allow", PolicyDocument.Effect.ALLOW,
                "instance:Start", resource(FIRST)));
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "member-token").statusCode())
                .isEqualTo(200);
        Mockito.verify(backend).start(Mockito.any());

        attach("u-member", Session.SubjectType.USER, policy("p-allow", PolicyDocument.Effect.ALLOW,
                "instance:Start", resource(FIRST)), policy("p-deny", PolicyDocument.Effect.DENY,
                "instance:Start", resource(FIRST)));
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "member-token").statusCode())
                .isEqualTo(403);
        Mockito.verify(backend, Mockito.times(1)).start(Mockito.any());
        attachments.clear();
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "member-token").statusCode())
                .isEqualTo(403);
    }

    @Test
    void credentialNeedsItsOwnGrantAndTheCreatorsCurrentGrant() throws Exception {
        attach("u-member", Session.SubjectType.USER, policy("p-creator", PolicyDocument.Effect.ALLOW,
                "instance:Start", resource(FIRST)));
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "credential-token").statusCode())
                .isEqualTo(403);
        attachments.remove(new PrincipalReference(ACCOUNT, "u-member", Session.SubjectType.USER));
        attach("cre-1", Session.SubjectType.CREDENTIAL, policy("p-credential", PolicyDocument.Effect.ALLOW,
                "instance:Start", resource(FIRST)));
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "credential-token").statusCode())
                .isEqualTo(403);
        attach("u-member", Session.SubjectType.USER, policy("p-creator", PolicyDocument.Effect.ALLOW,
                "instance:Start", resource(FIRST)));
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "credential-token").statusCode())
                .isEqualTo(200);
        Mockito.when(users.get("u-member", true)).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "credential-token").statusCode())
                .isEqualTo(403);
        Mockito.when(users.get("u-member", true)).thenReturn(found(User.builder()
                .userId("u-member").accountId(ACCOUNT).build()));
        attach("u-member", Session.SubjectType.USER, policy("p-creator-deny", PolicyDocument.Effect.DENY,
                "instance:Start", resource(FIRST)));
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "credential-token").statusCode())
                .isEqualTo(403);
        credential.set(credential.get().toBuilder().revoked(true).build());
        Assertions.assertThat(send("POST", "/instances/start", idBody(FIRST), "credential-token").statusCode())
                .isEqualTo(403);
        Mockito.verify(backend, Mockito.times(1)).start(Mockito.any());
    }

    @Test
    void listNeedsAccountGrantAndPerInstanceDescribeGrants() throws Exception {
        attach("u-member", Session.SubjectType.USER, policy("p-list", PolicyDocument.Effect.ALLOW,
                "instance:List", "mc:instance:a-1:account/a-1"));
        Assertions.assertThat(send("GET", "/instances", "", "member-token").body()).isEqualTo("[]");
        attach("u-member", Session.SubjectType.USER, policy("p-list", PolicyDocument.Effect.ALLOW,
                "instance:List", "mc:instance:a-1:account/a-1"),
                policy("p-describe", PolicyDocument.Effect.ALLOW, "instance:Describe", "mc:instance:a-1:instance/*"),
                policy("p-deny-second", PolicyDocument.Effect.DENY, "instance:Describe", resource(SECOND)));
        var response = send("GET", "/instances", "", "member-token");
        Assertions.assertThat(response.statusCode()).isEqualTo(200);
        Assertions.assertThat(response.body()).contains(FIRST.id()).doesNotContain(SECOND.id(), FOREIGN.id());
    }

    @Test
    void policyStorageFailureAbortsBeforeBackendWork() throws Exception {
        Mockito.doReturn(CompletableFuture.failedFuture(
                new AuthorizationStoreException("private storage failure", null)))
                .when(policies).listAttached(Mockito.any());
        var response = send("POST", "/instances/start", idBody(FIRST), "member-token");
        Assertions.assertThat(response.statusCode()).isEqualTo(500);
        Assertions.assertThat(response.body()).doesNotContain("private storage failure");
        Mockito.verify(backend, Mockito.never()).start(Mockito.any());
        Assertions.assertThat(auditEvents.getLast().outcome()).isEqualTo(AuthorizationAuditEvent.Outcome.ERROR);
    }

    @Test
    void instanceStorageFailureDoesNotBecomePermissionDenial() throws Exception {
        Mockito.when(instances.get(FIRST.id())).thenReturn(CompletableFuture.failedFuture(
                new IllegalStateException("private instance storage failure")));
        var response = send("POST", "/instances/describe", idBody(FIRST), "owner-token");
        Assertions.assertThat(response.statusCode()).isEqualTo(500);
        Assertions.assertThat(response.body()).doesNotContain("private instance storage failure");
        Mockito.verifyNoInteractions(backend);
    }

    private static AuthenticatedSession caller(AuthenticateRequest request) {
        if (request.bearerToken() == null) {
            throw new UnauthorizedException("Invalid credentials");
        }
        return switch (request.bearerToken()) {
            case "owner-token" -> new AuthenticatedSession(ACCOUNT, "u-owner", Session.SubjectType.USER);
            case "member-token" -> MEMBER;
            case "credential-token" -> new AuthenticatedSession(ACCOUNT, "cre-1", Session.SubjectType.CREDENTIAL);
            default -> throw new UnauthorizedException("Invalid credentials");
        };
    }

    private void attach(String subjectId, Session.SubjectType type, Policy... attached) {
        attachments.put(new PrincipalReference(ACCOUNT, subjectId, type), List.of(attached));
    }

    private static Policy policy(String id, PolicyDocument.Effect effect, String action, String resource) {
        return new Policy(id, ACCOUNT, 1, new PolicyDocument(1,
                List.of(new PolicyDocument.Statement(effect, List.of(action), List.of(resource)))));
    }

    private static String resource(Instance instance) {
        return "mc:instance:" + instance.accountId() + ":instance/" + instance.id();
    }

    private static String idBody(Instance instance) {
        return "{\"instanceId\":\"" + instance.id() + "\"}";
    }

    private static String createBody(String claimedAccount) {
        return "{\"name\":\"new\",\"cpu\":1,\"memory\":1,\"accountId\":\""
                + claimedAccount + "\"}";
    }

    private HttpResponse<String> send(String method, String path, String body, String token) throws Exception {
        return send(method, path, body, token, "application/json");
    }

    private HttpResponse<String> send(String method, String path, String body, String token, String type)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + app.port() + path))
                .header("Content-Type", type).method(method, HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Instance instance(String id, String name, String accountId) {
        return Instance.builder().id(id).name(name).accountId(accountId).state(InstanceState.STOPPED).build();
    }

    private static <T> CompletableFuture<Optional<T>> found(T value) {
        return CompletableFuture.completedFuture(Optional.of(value));
    }

    private static <T> CompletableFuture<T> foundItem(T value) {
        return CompletableFuture.completedFuture(value);
    }
}
