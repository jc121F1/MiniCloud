package jc121f1.mc016;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.MountType;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.volume.DockerVolumes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CopyTest {
    private static final String IMAGE = "busybox@sha256:47e8a8e752c64dd4f9135800f970f5a666ad53e2d3fea8e2fba8eea4ebe6fb1a";
    private static final String QUALIFIED = "minicloud.storage.qualified";
    private final DockerClient docker = Mockito.mock(DockerClient.class, Mockito.RETURNS_DEEP_STUBS);
    private final DockerVolumes backend = new DockerVolumes(docker);
    private final String volume = "vol-" + UUID.randomUUID();
    private final String snapshot = "snap-" + UUID.randomUUID();
    private String previous;

    @BeforeEach
    void setup() {
        previous = System.setProperty(QUALIFIED, "true");
    }

    @AfterEach
    void reset() {
        if (previous == null) {
            System.clearProperty(QUALIFIED);
        } else {
            System.setProperty(QUALIFIED, previous);
        }
    }

    private void bounded(String id) {
        var storage = docker.inspectVolumeCmd("MiniCloud-" + id).exec();
        Mockito.when(storage.getName()).thenReturn("MiniCloud-" + id);
        Mockito.when(storage.getDriver()).thenReturn("local");
        Mockito.when(storage.getLabels()).thenReturn(Map.of("minicloud.volume-id", id));
        Mockito.when(storage.getOptions()).thenReturn(Map.of("size", "67108864"));
    }

    private CreateContainerCmd prepare(int status) {
        bounded(volume);
        bounded(snapshot);
        var create = Mockito.mock(CreateContainerCmd.class, Mockito.RETURNS_SELF);
        var created = Mockito.mock(com.github.dockerjava.api.command.CreateContainerResponse.class);
        Mockito.when(created.getId()).thenReturn("helper");
        Mockito.when(create.exec()).thenReturn(created);
        Mockito.when(docker.createContainerCmd(IMAGE)).thenReturn(create);
        Mockito.when(docker.waitContainerCmd("helper").start().awaitStatusCode(90, TimeUnit.SECONDS)).thenReturn(status);
        return create;
    }

    @Test
    void usesOnlyBoundedNamedVolumesAndNoNetwork() {
        var create = prepare(0);
        backend.copy(volume, snapshot);
        var host = ArgumentCaptor.forClass(HostConfig.class);
        Mockito.verify(create).withHostConfig(host.capture());
        Mockito.verify(create).withPlatform("linux/amd64");
        Mockito.verify(create).withName("MiniCloud-copy-" + snapshot);
        assertThat(host.getValue().getNetworkMode()).isEqualTo("none");
        assertThat(host.getValue().getReadonlyRootfs()).isTrue();
        var mounts = host.getValue().getMounts();
        assertThat(mounts).hasSize(2).allSatisfy(m -> {
            assertThat(m.getType()).isEqualTo(MountType.VOLUME);
            assertThat(m.getVolumeOptions().getNoCopy()).isTrue();
        });
        assertThat(mounts.getFirst().getSource()).isEqualTo("MiniCloud-" + volume);
        assertThat(mounts.getFirst().getReadOnly()).isTrue();
        assertThat(mounts.getLast().getSource()).isEqualTo("MiniCloud-" + snapshot);
        assertThat(mounts.getLast().getReadOnly()).isFalse();
        Mockito.verify(docker.removeContainerCmd("helper").withForce(true)).exec();
    }

    @Test
    void failedRestoreRemovesHelperAndRejectsPartialResult() {
        prepare(1);
        assertThatThrownBy(() -> backend.copy(snapshot, volume)).isInstanceOf(ConflictException.class);
        Mockito.verify(docker.removeContainerCmd("helper").withForce(true)).exec();
    }

    @Test
    void uncertainResultCleansUpAndDoesNotPublish() {
        prepare(0);
        Mockito.when(docker.waitContainerCmd("helper").start().awaitStatusCode(90, TimeUnit.SECONDS))
                .thenThrow(new com.github.dockerjava.api.exception.DockerClientException("timeout"));
        assertThatThrownBy(() -> backend.copy(snapshot, volume)).isInstanceOf(ConflictException.class);
        Mockito.verify(docker.removeContainerCmd("helper").withForce(true)).exec();
    }

    @Test
    void refusesUnqualifiedCapacityDriftDirectMountAndInvalidIdentities() {
        assertThatThrownBy(() -> backend.mount(snapshot, "/data")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> backend.copy("vol-../host", snapshot)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> backend.copy(volume, volume)).isInstanceOf(ConflictException.class);
        System.clearProperty(QUALIFIED);
        assertThatThrownBy(() -> backend.copy(snapshot, volume)).isInstanceOf(ConflictException.class);
        Mockito.verifyNoInteractions(docker);
        System.setProperty(QUALIFIED, "true");
        bounded(snapshot);
        bounded(volume);
        Mockito.when(docker.inspectVolumeCmd("MiniCloud-" + volume).exec().getOptions()).thenReturn(Map.of());
        assertThatThrownBy(() -> backend.copy(snapshot, volume)).isInstanceOf(ConflictException.class);
        Mockito.verify(docker, Mockito.never()).createContainerCmd(Mockito.anyString());
    }

    @Test
    void interruptedCopyCleanupRequiresMatchingHelper() {
        bounded(snapshot);
        var helper = docker.inspectContainerCmd("MiniCloud-copy-" + snapshot).exec();
        Mockito.when(helper.getId()).thenReturn("orphan");
        Mockito.when(helper.getConfig().getImage()).thenReturn(IMAGE);
        Mockito.when(helper.getConfig().getLabels()).thenReturn(Map.of("minicloud.copy-destination", volume));
        assertThatThrownBy(() -> backend.delete(snapshot)).isInstanceOf(ConflictException.class);
        Mockito.verify(docker, Mockito.never()).removeContainerCmd(Mockito.anyString());
        Mockito.verify(docker, Mockito.never()).removeVolumeCmd(Mockito.anyString());
        Mockito.when(helper.getConfig().getLabels()).thenReturn(Map.of("minicloud.copy-destination", snapshot));
        new DockerVolumes(docker).delete(snapshot);
        Mockito.verify(docker.removeContainerCmd("orphan").withForce(true)).exec();
        Mockito.verify(docker.removeVolumeCmd("MiniCloud-" + snapshot)).exec();
    }
}
