package jc121f1.mc037;

import jc121f1.dagger.ServiceModule;
import jc121f1.dagger.instance.InstanceServiceModule;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.volume.AttachmentCatalog;
import jc121f1.services.volume.AttachmentCatalog.Kind;
import jc121f1.services.volume.DockerVolumes;
import jc121f1.services.volume.VolumeBackend;
import jc121f1.integration.testdagger.DaggerTestInstanceWebServiceComponent;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.wbs.services.InstanceWebService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StorageTest {
    private static final long SIZE = 67108864L;

    private static AuthenticatedSession owner() {
        return new AuthenticatedSession("a-" + UUID.randomUUID(), "u-test", Session.SubjectType.USER);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
    void storageRouteRequiresManagementAndBlocksLegacyAllocation() throws Exception {
        try (var resources = new RuntimeResources(); var http = HttpClient.newHttpClient()) {
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            var backend = Mockito.mock(VolumeBackend.class);
            var auth = Mockito.mock(AuthorizationService.class);
            var catalog = new AttachmentCatalog(client, backend, auth);
            var user = owner();
            var component = Mockito.spy(DaggerTestInstanceWebServiceComponent.create());
            Mockito.when(component.authService().authenticate(Mockito.any())).thenReturn(user);
            Mockito.doReturn(catalog).when(component).catalog();
            var app = new InstanceWebService(component).create().start("127.0.0.1", 0);
            try {
                var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/v1/storage"))
                        .timeout(java.time.Duration.ofSeconds(10)).header("Authorization", "Bearer synthetic").build();
                var id = catalog.create(user, Kind.VOLUME).id();
                var result = http.send(req, HttpResponse.BodyHandlers.ofString());
                assertThat(result.statusCode()).isEqualTo(200);
                assertThat(result.body()).contains("\"reservedBytes\":67108864", "\"limitBytes\":536870912");
                catalog.delete(user, Kind.VOLUME, id);
                var legacy = "vol-" + UUID.randomUUID();
                client.putItem(p -> p.tableName("MiniCloudAttachments").item(java.util.Map.of(
                        "tenant", software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromS(user.accountId()),
                        "rid", software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromS(legacy),
                        "phase", software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromS("AVAILABLE"),
                        "refs", software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromN("0")))).join();
                assertThat(catalog.storage(user).legacyVolumes()).isOne();
                assertThat(attempt(catalog, user)).isFalse();
                assertThatThrownBy(() -> catalog.authorizeUse(user, Kind.VOLUME, legacy))
                        .isInstanceOf(ConflictException.class);
                catalog.delete(user, Kind.VOLUME, legacy);
                Mockito.doThrow(new AuthorizationDeniedException()).when(auth)
                        .authorize(Mockito.eq(user), Mockito.eq(jc121f1.services.volume.AttachmentAction.MANAGE_VOLUMES),
                                Mockito.any());
                assertThat(http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
            } finally {
                app.stop();
            }
        }
    }

    private static boolean attempt(AttachmentCatalog catalog, AuthenticatedSession user) {
        try {
            catalog.create(user, Kind.VOLUME);
            return true;
        } catch (ConflictException rejected) {
            return false;
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
    void retainedAndUncertainVolumesStayChargedAcrossRestart() {
        try (var resources = new RuntimeResources()) {
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            var backend = Mockito.mock(VolumeBackend.class);
            var auth = Mockito.mock(AuthorizationService.class);
            var catalog = new AttachmentCatalog(client, backend, auth);
            var user = owner();
            Mockito.doThrow(new ConflictException("lost response")).doNothing().when(backend).create(Mockito.anyString());
            assertThat(attempt(catalog, user)).isFalse();
            var stranded = catalog.list(user, Kind.VOLUME).getFirst();
            assertThat(stranded.phase()).isEqualTo("CREATING");
            for (int i = 0; i < 6; i++) {
                assertThat(catalog.create(user, Kind.VOLUME).capacityBytes()).isEqualTo(SIZE);
            }
            var left = CompletableFuture.supplyAsync(() -> attempt(catalog, user));
            var right = CompletableFuture.supplyAsync(() -> attempt(catalog, user));
            assertThat(left.join()).isNotEqualTo(right.join());
            var restarted = new AttachmentCatalog(client, backend, auth);
            assertThat(restarted.storage(user)).isEqualTo(new AttachmentCatalog.Storage(8 * SIZE, 8 * SIZE, 0));
            assertThat(restarted.storage(owner()).reservedBytes()).isZero();
            assertThat(attempt(restarted, user)).isFalse();
            Mockito.verify(backend, Mockito.times(8)).create(Mockito.anyString());
            Mockito.doThrow(new ConflictException("lost removal")).doNothing().when(backend).delete(stranded.id());
            assertThatThrownBy(() -> restarted.delete(user, Kind.VOLUME, stranded.id())).isInstanceOf(ConflictException.class);
            assertThat(attempt(restarted, user)).isFalse();
            restarted.delete(user, Kind.VOLUME, stranded.id());
            assertThatThrownBy(() -> restarted.delete(user, Kind.VOLUME, stranded.id())).isInstanceOf(ConflictException.class);
            assertThat(attempt(restarted, user)).isTrue();
            assertThat(attempt(restarted, user)).isFalse();
            restarted.list(user, Kind.VOLUME).forEach(entry -> restarted.delete(user, Kind.VOLUME, entry.id()));
            assertThat(restarted.storage(user).reservedBytes()).isZero();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MC037UnsupportedDocker", matches = "True")
    void unsupportedLocalDriverNeverFallsBack() {
        String id = "vol-" + UUID.randomUUID();
        String flag = "minicloud.storage.qualified";
        String previous = System.getProperty(flag);
        try (var resources = new RuntimeResources()) {
            var docker = InstanceServiceModule.dockerClient("unix:///var/run/docker.sock", resources);
            var volumes = new DockerVolumes(docker);
            System.clearProperty(flag);
            assertThatThrownBy(() -> volumes.create(id)).isInstanceOf(ConflictException.class)
                    .hasMessageContaining("qualification");
            System.setProperty(flag, "true");
            try {
                assertThatThrownBy(() -> volumes.create(id)).isInstanceOf(ConflictException.class)
                        .hasMessageContaining("creation failed");
                assertThatThrownBy(() -> docker.inspectVolumeCmd("MiniCloud-" + id).exec())
                        .isInstanceOf(com.github.dockerjava.api.exception.NotFoundException.class);
            } finally {
                volumes.delete(id);
            }
        } finally {
            if (previous == null) {
                System.clearProperty(flag);
            } else {
                System.setProperty(flag, previous);
            }
        }
    }
}
