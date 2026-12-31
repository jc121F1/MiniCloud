package jc121f1.mc013;

import jc121f1.dagger.ServiceModule;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import jc121f1.services.instance.store.nosql.DynamoDbInstanceStore;
import jc121f1.services.volume.AttachmentCatalog;
import jc121f1.services.volume.AttachmentCatalog.Kind;
import jc121f1.services.volume.VolumeBackend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
class AttachmentCatalogTest {
    @Test
    void oneWriterEvenWithRacingAdmissionsAndLostDeleteResponse() {
        try (var resources = new RuntimeResources()) {
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            var backend = Mockito.mock(VolumeBackend.class);
            var catalog = new AttachmentCatalog(client, backend, Mockito.mock(AuthorizationService.class));
            var owner = new AuthenticatedSession("a-" + UUID.randomUUID(), "u-test", Session.SubjectType.USER);
            var other = new AuthenticatedSession("a-" + UUID.randomUUID(), "u-other", Session.SubjectType.USER);
            var store = new DynamoDbInstanceStore(client);
            store.initialize().join();
            var started = new java.util.concurrent.CompletableFuture<String>();
            var resume = new java.util.concurrent.CompletableFuture<Void>();
            Mockito.doAnswer(call -> {
                started.complete(call.getArgument(0));
                return resume.join();
            }).when(backend).create(Mockito.anyString());
            var creating = java.util.concurrent.CompletableFuture.supplyAsync(() -> catalog.create(owner, Kind.VOLUME));
            try {
                String inProgress = started.orTimeout(10, java.util.concurrent.TimeUnit.SECONDS).join();
                assertThatThrownBy(() -> catalog.delete(owner, Kind.VOLUME, inProgress))
                        .isInstanceOf(ConflictException.class);
            } finally {
                resume.complete(null);
            }
            String volume = creating.join().id();
            String network = catalog.create(owner, Kind.NETWORK).id();
            assertThat(catalog.list(other, Kind.VOLUME)).isEmpty();
            assertThatThrownBy(() -> catalog.authorizeUse(other, Kind.VOLUME, volume))
                    .isInstanceOf(ResourceNotFoundException.class);
            var instance = Instance.builder().accountId(owner.accountId()).name("disk-" + UUID.randomUUID())
                    .id("i-" + UUID.randomUUID()).volumeId(volume).mountPath("/data").networkId(network)
                    .cpu(1).memory(64).state(InstanceState.STOPPED).createdAt(Instant.now()).build();
            var second = instance.toBuilder().id("i-" + UUID.randomUUID()).name("disk-" + UUID.randomUUID()).build();
            var firstWrite = store.create(instance).exceptionally(failure -> null);
            var secondWrite = store.create(second).exceptionally(failure -> null);
            var winner = firstWrite.join();
            var another = secondWrite.join();
            assertThat(winner == null).isNotEqualTo(another == null);
            assertThat(catalog.list(owner, Kind.NETWORK).getFirst().attachments()).isEqualTo(1);
            assertThatThrownBy(() -> catalog.delete(owner, Kind.VOLUME, volume)).isInstanceOf(ConflictException.class);
            assertThatThrownBy(() -> catalog.delete(owner, Kind.NETWORK, network)).isInstanceOf(ConflictException.class);
            Mockito.verify(backend, Mockito.never()).delete(volume);
            store.delete(winner == null ? another : winner).join();
            assertThat(catalog.list(owner, Kind.VOLUME).getFirst().attachments()).isZero();
            Mockito.doThrow(new IllegalStateException("lost response")).doNothing().when(backend).delete(volume);
            assertThatThrownBy(() -> catalog.delete(owner, Kind.VOLUME, volume)).isInstanceOf(IllegalStateException.class);
            assertThat(catalog.list(owner, Kind.VOLUME).getFirst().phase()).isEqualTo("DELETING");
            assertThatThrownBy(() -> store.create(second).join()).hasRootCauseInstanceOf(ConflictException.class);
            catalog.delete(owner, Kind.VOLUME, volume);
            catalog.delete(owner, Kind.NETWORK, network);
            assertThat(catalog.list(owner, Kind.VOLUME)).isEmpty();
        }
    }
}
