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
import org.junit.jupiter.api.Assertions;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;


class ImageTest {
    private static final String ID = "img-12345678-1234-1234-1234-123456789abc";
    private static final String TAG = "minicloud-mc016:" + ID;
    private static final String PIN = "sha256:" + "a".repeat(64);
    private static final Map<String, String> LABELS = Map.of("minicloud.instance-id", "i-1", "minicloud.image-id", ID);
    private static final Instance SOURCE = Instance.builder().id("i-1").state(InstanceState.STOPPED)
            .image("busybox@sha256:47e8a8e752c64dd4f9135800f970f5a666ad53e2d3fea8e2fba8eea4ebe6fb1a")
            .imageExplicit(true).imageDigest("sha256:" + "b".repeat(64))
            .command("/bin/sleep").args(List.of("900")).build();
    private final DockerClient docker = Mockito.mock(DockerClient.class, Mockito.RETURNS_DEEP_STUBS);
    private final DockerImages images = new DockerImages(docker);

    private ContainerConfig config(Map<String, String> labels) {
        var config = Mockito.mock(ContainerConfig.class);
        Mockito.when(config.getEntrypoint()).thenReturn(new String[]{"/bin/sleep"});
        Mockito.when(config.getCmd()).thenReturn(new String[]{"900"});
        Mockito.when(config.getLabels()).thenReturn(labels);
        Mockito.when(config.getEnv()).thenReturn(new String[]{"PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"});
        return config;
    }

    private InspectContainerResponse fixture() {
        var container = Mockito.mock(Container.class);
        Mockito.when(container.getId()).thenReturn("container");
        Mockito.when(container.getNames()).thenReturn(new String[]{"/MiniCloud-i-1"});
        Mockito.when(container.getLabels()).thenReturn(Map.of("minicloud.instance-id", "i-1"));
        Mockito.when(container.getState()).thenReturn("exited");
        Mockito.when(docker.listContainersCmd().withShowAll(true).exec()).thenReturn(List.of(container));
        var actual = docker.inspectContainerCmd("container").withSize(true).exec();
        Mockito.when(actual.getId()).thenReturn("container");
        Mockito.when(actual.getName()).thenReturn("/MiniCloud-i-1");
        Mockito.when(actual.getImageId()).thenReturn(SOURCE.imageDigest());
        Mockito.when(docker.inspectImageCmd(SOURCE.image()).exec().getId()).thenReturn(SOURCE.imageDigest());
        Mockito.when(actual.getState().getStatus()).thenReturn("exited");
        Mockito.when(actual.getState().getRunning()).thenReturn(false);
        Mockito.when(actual.getHostConfig().getNetworkMode()).thenReturn("bridge");
        Mockito.when(actual.getHostConfig().getPrivileged()).thenReturn(false);
        Mockito.when(actual.getMounts()).thenReturn(List.of());
        var config = config(container.getLabels());
        Mockito.when(actual.getConfig()).thenReturn(config);
        Mockito.when(actual.getSizeRootFs()).thenReturn(1234567L);
        return actual;
    }

    private InspectImageResponse commit() {
        var image = new InspectImageResponse().withId(PIN).withConfig(config(LABELS)).withSize(1234567L);
        Mockito.when(docker.inspectImageCmd(TAG).exec()).thenThrow(new NotFoundException("absent")).thenReturn(image);
        var commit = Mockito.mock(CommitCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(docker.commitCmd("container")).thenReturn(commit);
        Mockito.when(commit.exec()).thenReturn(PIN);
        return image;
    }

    @Test void retriesReuseCommittedPinWithoutRequiringSource() {
        fixture();
        commit();
        Mockito.clearInvocations(docker);
        Assertions.assertEquals(PIN, images.capture(SOURCE, ID));
        Assertions.assertEquals(PIN, new DockerImages(docker).capture(SOURCE, ID));
        Assertions.assertEquals(PIN, images.resolve(ID));
        Mockito.verify(docker, Mockito.times(1)).commitCmd("container");
        Mockito.verify(docker.commitCmd("container")).withLabels(LABELS);
        Mockito.verify(docker, Mockito.times(1)).listContainersCmd();
    }

    @Test void rejectsUnapprovedSourcesBeforeDocker() {
        for (Instance other : List.of(SOURCE.toBuilder().state(InstanceState.RUNNING).build(),
                SOURCE.toBuilder().imageExplicit(false).build(), SOURCE.toBuilder().image("busybox").build(),
                SOURCE.toBuilder().command("/bin/sh").build(), SOURCE.toBuilder().args(List.of("1")).build(),
                SOURCE.toBuilder().volumeId("vol-1").build(), SOURCE.toBuilder().networkId("net-1").build(),
                SOURCE.toBuilder().launchPublicKey("synthetic").build(), SOURCE.toBuilder().keyPairId("key").build(),
                SOURCE.toBuilder().env(Map.of("TEST", "1")).build(), SOURCE.toBuilder().tags(Map.of("TEST", "1")).build(),
                SOURCE.toBuilder().containerPort(8080).build())) {
            Assertions.assertThrows(ConflictException.class, () -> images.capture(other, ID));
        }
        Assertions.assertThrows(IllegalArgumentException.class, () -> images.delete("busybox"));
        Mockito.verifyNoInteractions(docker);
    }

    @Test void rejectsActualContainerDriftBeforeCommit() {
        var actual = fixture();
        Mockito.when(docker.inspectImageCmd(TAG).exec()).thenThrow(new NotFoundException("absent"));
        Mockito.when(actual.getState().getRunning()).thenReturn(true, false);
        Assertions.assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        Mockito.when(actual.getSizeRootFs()).thenReturn(67108865L, 1234567L);
        Assertions.assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        Mockito.when(actual.getMounts()).thenReturn(List.of(Mockito.mock(InspectContainerResponse.Mount.class)));
        Assertions.assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        Mockito.when(actual.getMounts()).thenReturn(List.of());
        Mockito.when(actual.getImageId()).thenReturn(PIN, SOURCE.imageDigest());
        Assertions.assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        Mockito.when(actual.getConfig().getEnv()).thenReturn(new String[]{"TEST=1"});
        Assertions.assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        Mockito.verify(docker, Mockito.never()).commitCmd(Mockito.anyString());
    }

    @Test void oversizedCommitCanOnlyBeRemovedAndRemovalIsRetryable() {
        fixture();
        commit().withSize(67108865L);
        Assertions.assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        Assertions.assertThrows(ConflictException.class, () -> images.resolve(ID));
        var removal = Mockito.mock(RemoveImageCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(docker.removeImageCmd(TAG)).thenReturn(removal);
        images.delete(ID);
        Mockito.verify(removal).withNoPrune(true);
        Mockito.verify(removal).exec();
        Mockito.when(docker.inspectImageCmd(TAG).exec()).thenThrow(new NotFoundException("absent"));
        images.delete(ID);
        Assertions.assertThrows(ConflictException.class, () -> images.resolve(ID));
        Mockito.verify(docker, Mockito.times(1)).removeImageCmd(TAG);
    }

    @Test void neverOverwriteResolveOrDeleteForeignTag() {
        var image = new InspectImageResponse().withId(PIN).withConfig(config(Map.of())).withSize(1234567L);
        Mockito.when(docker.inspectImageCmd(TAG).exec()).thenReturn(image);
        Assertions.assertThrows(ConflictException.class, () -> images.capture(SOURCE, ID));
        Assertions.assertThrows(ConflictException.class, () -> images.resolve(ID));
        Assertions.assertThrows(ConflictException.class, () -> images.delete(ID));
        Mockito.verify(docker, Mockito.never()).commitCmd(Mockito.anyString());
        Mockito.verify(docker, Mockito.never()).removeImageCmd(Mockito.anyString());
    }
}
