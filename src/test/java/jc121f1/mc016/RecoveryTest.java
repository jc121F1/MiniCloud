package jc121f1.mc016;

import jc121f1.dagger.ServiceModule;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.authz.ActionDescriptor;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.authz.AuthorizationRules;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import jc121f1.services.volume.AttachmentAction;
import jc121f1.services.volume.AttachmentCatalog;
import jc121f1.services.volume.AttachmentCatalog.Kind;
import jc121f1.services.volume.VolumeBackend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecoveryTest {
    private static AuthenticatedSession owner() {
        return new AuthenticatedSession("a-" + UUID.randomUUID(), "u-test", Session.SubjectType.USER);
    }

    @Test
    void recoveryIsOwnerOnly() {
        var rules = new AuthorizationRules();
        var action = ActionDescriptor.from(AttachmentAction.RECOVERY);
        assertThat(rules.ownerOnly(action)).isTrue();
        assertThat(rules.credentialAllowed(action)).isFalse();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
    void restartReplayIsolationAndCapacity() {
        try (var resources = new RuntimeResources()) {
            var client = ServiceModule.dynamoDbAsyncClient(resources);
            var backend = Mockito.mock(VolumeBackend.class);
            var auth = Mockito.mock(AuthorizationService.class);
            var catalog = new AttachmentCatalog(client, backend, auth);
            var user = owner();
            var foreign = owner();
            var volume = catalog.create(user, Kind.VOLUME);
            assertThatThrownBy(() -> catalog.derive(foreign, Kind.SNAPSHOT, volume.id(), "one", null))
                    .isInstanceOf(ConflictException.class);
            assertThat(catalog.storage(foreign).reservedBytes()).isZero();
            var snapshot = catalog.derive(user, Kind.SNAPSHOT, volume.id(), "one", null);
            catalog.delete(user, Kind.VOLUME, volume.id());
            var again = new AttachmentCatalog(client, backend, auth);
            assertThat(again.derive(user, Kind.SNAPSHOT, volume.id(), "one", null)).isEqualTo(snapshot);
            assertThatThrownBy(() -> again.derive(user, Kind.VOLUME, snapshot.id(), "one", null))
                    .isInstanceOf(ConflictException.class);
            var copy = again.derive(user, Kind.VOLUME, snapshot.id(), "two", null);
            Mockito.verify(backend).copy(volume.id(), snapshot.id());
            Mockito.verify(backend).copy(snapshot.id(), copy.id());
            var image = again.derive(user, Kind.IMAGE, "i-test", "three", () -> id -> "sha256:" + "a".repeat(64));
            assertThat(again.imagePin(user, image.id())).endsWith("a".repeat(64));
            assertThatThrownBy(() -> again.imagePin(foreign, image.id())).isInstanceOf(ResourceNotFoundException.class);
            assertThat(again.storage(user).reservedBytes()).isEqualTo(3L << 26);
            for (int i = 0; i < 5; i++) {
                again.create(user, Kind.VOLUME);
            }
            assertThatThrownBy(() -> again.derive(user, Kind.SNAPSHOT, copy.id(), "four", null))
                    .isInstanceOf(ConflictException.class);
            again.delete(user, Kind.SNAPSHOT, snapshot.id());
            again.delete(user, Kind.IMAGE, image.id(), id -> assertThat(id).isEqualTo(image.id()));
            again.list(user, Kind.VOLUME).forEach(entry -> again.delete(user, Kind.VOLUME, entry.id()));
            assertThat(again.storage(user).reservedBytes()).isZero();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
    void interruptedCopyLocksSourceUntilDestinationRemoval() {
        try (var resources = new RuntimeResources()) {
            var db = ServiceModule.dynamoDbAsyncClient(resources);
            var backend = Mockito.mock(VolumeBackend.class);
            var auth = Mockito.mock(AuthorizationService.class);
            var catalog = new AttachmentCatalog(db, backend, auth);
            var user = owner();
            var source = catalog.create(user, Kind.VOLUME).id();
            Mockito.doThrow(new ConflictException("synthetic interruption")).when(backend)
                    .copy(Mockito.eq(source), Mockito.anyString());
            assertThatThrownBy(() -> catalog.derive(user, Kind.SNAPSHOT, source, "lost", null))
                    .isInstanceOf(ConflictException.class);
            var restarted = new AttachmentCatalog(db, backend, auth);
            assertThatThrownBy(() -> restarted.delete(user, Kind.VOLUME, source)).isInstanceOf(ConflictException.class);
            assertThatThrownBy(() -> restarted.authorizeUse(user, Kind.VOLUME, source)).isInstanceOf(ConflictException.class);
            assertThat(restarted.storage(user).reservedBytes()).isEqualTo(2L << 26);
            var stranded = restarted.list(user, Kind.SNAPSHOT).getFirst();
            assertThat(stranded.phase()).isEqualTo("CREATING");
            restarted.delete(user, Kind.SNAPSHOT, stranded.id());
            restarted.delete(user, Kind.VOLUME, source);
            assertThat(restarted.storage(user).reservedBytes()).isZero();
        }
    }
}
