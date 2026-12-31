package jc121f1.mc016;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.CommitCmd;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.InspectImageResponse;
import com.github.dockerjava.api.command.RemoveImageCmd;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.ContainerConfig;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.volume.DockerImages;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ImageTest {
    private static final String ID = "img-12345678-1234-1234-1234-123456789abc";
    private static final String TAG = "minicloud-mc016:" + ID;
    private static final String PIN = "sha256:" + "a".repeat(64);
    private static final Map<String, String> LABELS = Map.of("minicloud.instance-id", "i-1", "minicloud.image-id", ID);
    private static final Instance SOURCE = Instance.builder().id("i-1").state(InstanceState.STOPPED)
            .image("busybox@sha256:47e8a8e752c64dd4f9135800f970f5a666ad53e2d3fea8e2fba8eea4ebe6fb1a")
            .imageExplicit(true).imageDigest("sha256:" + "b".repeat(64))
            .command("/bin/sleep").args(List.of("900")).build();
    private final DockerClient docker = mock(DockerClient.class, RETURNS_DEEP_STUBS);
    private final DockerImages images = new DockerImages(docker);

    private ContainerConfig config(Map<String, String> labels) {
        var config = mock(ContainerConfig.class);
        when(config.getEntrypoint()).thenReturn(new String[]{"/bin/sleep"});
        when(config.getCmd()).thenReturn(new String[]{"900"});
        when(config.getLabels()).thenReturn(labels);
        when(config.getEnv()).thenReturn(new String[]{"PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"});
        return config;
    }

    private InspectContainerResponse fixture() {
        var container = mock(Container.class);
        when(container.getId()).thenReturn("container");
        when(container.getNames()).thenReturn(new String[]{"/MiniCloud-i-1"});
        when(container.getLabels()).thenReturn(Map.of("minicloud.instance-id", "i-1"));
        when(container.getState()).thenReturn("exited");
        when(docker.listContainersCmd().withShowAll(true).exec()).thenReturn(List.of(container));
        var actual = docker.inspectContainerCmd("container").withSize(true).exec();
        when(actual.getId()).thenReturn("container");
        when(actual.getName()).thenReturn("/MiniCloud-i-1");
        when(actual.getImageId()).thenReturn(SOURCE.imageDigest());
        when(docker.inspectImageCmd(SOURCE.image()).exec().getId()).thenReturn(SOURCE.imageDigest());
        when(actual.getState().getStatus()).thenReturn("exited");
        when(actual.getState().getRunning()).thenReturn(false);
        when(actual.getHostConfig().getNetworkMode()).thenReturn("bridge");
        when(actual.getHostConfig().getPrivileged()).thenReturn(false);
        when(actual.getMounts()).thenReturn(List.of());
        var config = config(container.getLabels());
        when(actual.getConfig()).thenReturn(config);
        when(actual.getSizeRootFs()).thenReturn(1234567L);
        return actual;
    }

    private InspectImageResponse commit() {
        var image = new InspectImageResponse().withId(PIN).withConfig(config(LABELS)).withSize(1234567L);
        when(docker.inspectImageCmd(TAG).exec()).thenThrow(new NotFoundException("absent")).thenReturn(image);
        var commit = mock(CommitCmd.class, RETURNS_SELF);
        when(docker.commitCmd("container")).thenReturn(commit);
        when(commit.exec()).thenReturn(PIN);
        return image;
    }

    @Test void retriesReuseCommittedPinWithoutRequiringSource() {
        fixture();
        commit();
        clearInvocations(docker);
        assertEquals(PIN, images.capture(SOURCE, ID));
        assertEquals(PIN, new DockerImages(docker).capture(SOURCE, ID));
        assertEquals(PIN, images.resolve(ID));
        verify(docker, times(1)).commitCmd("container");
        verify(docker.commitCmd("container")).withLabels(LABELS);
        verify(docker, times(1)).listContainersCmd();
    }

    @Test void rejectsUnapprovedSourcesBeforeDocker() {
        for (Instance other : List.of(SOURCE.toBuilder().state(InstanceState.RUNNING).build(),
                SOURCE.toBuilder().imageExplicit(false).build(), SOURCE.toBuilder().image("busybox").build(),
                SOURCE.toBuilder().command("/bin/sh").build(), SOURCE.toBuilder().args(List.of("1")).build(),
                SOURCE.toBuilder().volumeId("vol-1").build(), SOURCE.toBuilder().networkId("net-1").build(),
                SOURCE.toBuilder().launchPublicKey("synthetic").build(), SOURCE.toBuilder().keyPairId("key").build(),
                SOURCE.toBuilder().env(Map.of("TEST", "1")).build(), SOURCE.toBuilder().tags(Map.of("TEST", "1")).build(),
                SOURCE.toBuilder().containerPort(8080).build())) {
            assertThrows(ConflictException.class, () -> images.capture(other, ID));
        }
        assertThrows(IllegalArgumentException.class, () -> images.delete("busybox"));
        verifyNoInteractions(docker);
    }

    @Test void rejectsActualContainerDriftBeforeCommit() {
        var actual = fixture();
        when(docker.inspectImageCmd(TAG).exec()).thenThrow(new NotFoundException("absent"));
        when(actual.getState().getRunning()).thenReturn(true, false);
        assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        when(actual.getSizeRootFs()).thenReturn(67108865L, 1234567L);
        assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        when(actual.getMounts()).thenReturn(List.of(mock(InspectContainerResponse.Mount.class)));
        assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        when(actual.getMounts()).thenReturn(List.of());
        when(actual.getImageId()).thenReturn(PIN, SOURCE.imageDigest());
        assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        when(actual.getConfig().getEnv()).thenReturn(new String[]{"TEST=1"});
        assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        verify(docker, never()).commitCmd(anyString());
    }

    @Test void oversizedCommitCanOnlyBeRemovedAndRemovalIsRetryable() {
        fixture();
        commit().withSize(67108865L);
        assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        assertThrows(ConflictException.class, () -> images.resolve(ID));
        var removal = mock(RemoveImageCmd.class, RETURNS_SELF);
        when(docker.removeImageCmd(TAG)).thenReturn(removal);
        images.delete(ID);
        verify(removal).withNoPrune(true);
        verify(removal).exec();
        when(docker.inspectImageCmd(TAG).exec()).thenThrow(new NotFoundException("absent"));
        images.delete(ID);
        assertThrows(ConflictException.class, () -> images.resolve(ID));
        verify(docker, times(1)).removeImageCmd(TAG);
    }

    @Test void neverOverwriteResolveOrDeleteForeignTag() {
        var image = new InspectImageResponse().withId(PIN).withConfig(config(Map.of())).withSize(1234567L);
        when(docker.inspectImageCmd(TAG).exec()).thenReturn(image);
        assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        assertThrows(ConflictException.class, () -> images.resolve(ID));
        assertThrows(ConflictException.class, () -> images.delete(ID));
        verify(docker, never()).commitCmd(anyString());
        verify(docker, never()).removeImageCmd(anyString());
    }
}
