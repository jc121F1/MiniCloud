package jc121f1.mc012;

import jc121f1.dagger.ServiceModule;
import jc121f1.integration.testdagger.DaggerTestInstanceWebServiceComponent;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.authorization.InstanceAction;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.quota.AccountQuota;
import jc121f1.services.instance.quota.QuotaExceededException;
import jc121f1.services.instance.store.nosql.DynamoDbInstanceStore;
import jc121f1.wbs.handlers.instance.InstanceHandlers;
import jc121f1.wbs.services.InstanceWebService;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
class QuotaLifecycleTest {
    private static final String ACCOUNT = "a-test";
    private static final AccountQuota LIMIT = new AccountQuota(2, 1, 256);

    @Test
    void startupInventoriesLegacyRowsBeforeAdmittingNewWork() {
        try (var resources = new RuntimeResources()) {
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            String table = "QuotaTest" + UUID.randomUUID();
            var legacy = new DynamoDbInstanceStore(client, table);
            legacy.initialize().join();
            try {
                var running = Instance.builder().name("old").id("i-old").accountId(ACCOUNT).cpu(1).memory(256)
                        .state(InstanceState.RUNNING).build();
                var stopped = running.toBuilder().name("idle").id("i-idle").state(InstanceState.STOPPED).build();
                legacy.create(running).join();
                legacy.create(stopped).join();
                var store = new DynamoDbInstanceStore(client, table, LIMIT);
                store.initialize().join();
                assertThat(store.quotas(ACCOUNT).usage()).isEqualTo(LIMIT);
                assertThat(store.get(AccountQuota.key(ACCOUNT).get("id").s(), true).join()).isEmpty();
                var start = stopped.toBuilder().state(InstanceState.STARTING).build();
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.update(stopped, start).join())
                        .hasRootCauseInstanceOf(QuotaExceededException.class);
                store.delete(running).join();
                store.update(stopped, start).join();
                assertThat(store.quotas(ACCOUNT).usage()).isEqualTo(new AccountQuota(1, 1, 256));
            } finally {
                client.deleteTable(t -> t.tableName(table)).join();
            }
        }
    }

    @Test
    void raceAndRestartPreserveExactlyOneReservation() {
        try (var resources = new RuntimeResources()) {
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            String table = "QuotaTest" + UUID.randomUUID();
            var store = new DynamoDbInstanceStore(client, table, LIMIT);
            store.initialize().join();
            try {
                var first = Instance.builder().name("first").id("i-1").accountId(ACCOUNT).cpu(1).memory(256)
                        .clientToken("first").state(InstanceState.STARTING).build();
                var second = first.toBuilder().name("second").id("i-2").clientToken("second").build();
                var a = store.create(first).handle((row, failure) -> row);
                var b = store.create(second).handle((row, failure) -> row);
                assertThat(a.join() == null).isNotEqualTo(b.join() == null);
                var loser = a.join() == null ? first : second;
                var winner = a.join() == null ? second : first;
                assertThat(store.list().join()).containsExactly(winner);
                assertThat(store.getByClientToken(ACCOUNT, loser.clientToken()).join()).isEmpty();
                store.initialize().join();
                assertThat(store.quotas(ACCOUNT).usage()).isEqualTo(new AccountQuota(1, 1, 256));
                assertThat(store.quotas("a-other").usage()).isEqualTo(new AccountQuota(0, 0, 0));
                store.delete(winner).join();
                assertThat(store.create(loser).join()).isEqualTo(loser);
            } finally {
                client.deleteTable(t -> t.tableName(table)).join();
            }
        }
    }

    @Test
    void httpRejectsCreateAndRestartUntilComputeIsReleased() throws Exception {
        try (var resources = new RuntimeResources(); var http = HttpClient.newHttpClient()) {
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            String table = "QuotaTest" + UUID.randomUUID();
            var store = new DynamoDbInstanceStore(client, table, LIMIT);
            store.initialize().join();
            var component = Mockito.spy(DaggerTestInstanceWebServiceComponent.create());
            var caller = new AuthenticatedSession(ACCOUNT, "u-test", Session.SubjectType.USER);
            Mockito.when(component.authService().authenticate(Mockito.any())).thenReturn(caller);
            Mockito.doReturn(store).when(component).initializableInstanceStore();
            var backend = component.computeBackend();
            Mockito.when(backend.create(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
            Mockito.when(backend.start(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
            Mockito.when(backend.stop(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
            Mockito.when(backend.delete(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
            var service = new InstanceServiceImpl(ServiceModule.clock(), backend, Mockito.mock(EventBus.class),
                    store, component.authorization());
            Mockito.doReturn(new InstanceHandlers(service)).when(component).instanceHandlers();
            var app = new InstanceWebService(component).create().start("127.0.0.1", 0);
            try {
                var base = URI.create("http://127.0.0.1:" + app.port() + "/v1/");
                String first = "{\"name\":\"first\",\"instanceType\":\"small\",\"clientToken\":\"one\"}";
                String second = "{\"name\":\"second\",\"instanceType\":\"small\"}";
                request(http, base.resolve("instances"), "POST", first, 200);
                request(http, base.resolve("instances"), "POST", first, 200);
                request(http, base.resolve("instances"), "POST", second, 409);
                Mockito.verify(backend).create(Mockito.any());
                var id = store.list().join().getFirst().id();
                awaitState(store, id, InstanceState.RUNNING);
                request(http, base.resolve("instances/" + id + "/stop"), "POST", "", 202);
                awaitState(store, id, InstanceState.STOPPED);
                assertThat(store.quotas(ACCOUNT).usage()).isEqualTo(new AccountQuota(1, 0, 0));
                request(http, base.resolve("instances"), "POST", second, 200);
                request(http, base.resolve("instances/" + id + "/start"), "POST", "", 409);
                var other = store.list().join().stream().filter(row -> !row.id().equals(id)).findFirst().orElseThrow();
                awaitState(store, other.id(), InstanceState.RUNNING);
                assertThat(request(http, base.resolve("quotas"), "GET", "", 200))
                        .contains("\"usage\"", "\"memoryMiB\":256", "\"instances\":2");
                request(http, base.resolve("instances/" + id), "DELETE", "", 204);
                assertThat(store.quotas(ACCOUNT).usage()).isEqualTo(new AccountQuota(1, 1, 256));
                request(http, base.resolve("instances/" + other.id()), "DELETE", "", 204);
                assertThat(store.quotas(ACCOUNT).usage()).isEqualTo(new AccountQuota(0, 0, 0));
                var authorization = component.authorization();
                Mockito.doThrow(new AuthorizationDeniedException()).when(authorization)
                        .authorize(Mockito.eq(caller), Mockito.eq(InstanceAction.LIST), Mockito.any());
                request(http, base.resolve("quotas"), "GET", "", 403);
            } finally {
                app.stop();
                service.close();
                client.deleteTable(t -> t.tableName(table)).join();
            }
        }
    }

    private static void awaitState(DynamoDbInstanceStore store, String id, InstanceState state) {
        Awaitility.await().atMost(Duration.ofSeconds(5))
                .until(() -> store.get(id, true).join().orElseThrow().state() == state);
    }

    private static String request(HttpClient http, URI uri, String method, String body, int expected) throws Exception {
        var req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .header("Authorization", "Bearer synthetic").method(method, HttpRequest.BodyPublishers.ofString(body));
        var response = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
        if (expected == 409) {
            assertThat(response.body()).contains(QuotaExceededException.MESSAGE, "\"outcomeUnknown\":false");
        }
        return response.body();
    }
}
