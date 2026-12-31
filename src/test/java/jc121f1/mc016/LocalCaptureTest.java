package jc121f1.mc016;

import jc121f1.dagger.instance.InstanceServiceModule;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.volume.DockerImages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "MC016SyntheticDocker", matches = "True")
class LocalCaptureTest {
    @Test
    void captureOnlyStoppedAndRelaunchAfterSourceDeletion() throws Exception {
        try (var resources = new RuntimeResources()) {
            var docker = InstanceServiceModule.dockerClient("unix:///var/run/docker.sock", resources);
            var images = new DockerImages(docker);
            String base = "busybox@sha256:47e8a8e752c64dd4f9135800f970f5a666ad53e2d3fea8e2fba8eea4ebe6fb1a";
            String id = "img-" + UUID.randomUUID();
            var source = Instance.builder().id("i-" + UUID.randomUUID()).state(InstanceState.STOPPED)
                    .image(base).imageExplicit(true).imageDigest(docker.inspectImageCmd(base).exec().getId())
                    .command("/bin/sleep").args(List.of("900")).build();
            var container = docker.createContainerCmd(source.imageDigest()).withName("MiniCloud-" + source.id())
                    .withLabels(Map.of("minicloud.instance-id", source.id())).withEntrypoint("/bin/sleep")
                    .withCmd("900").exec().getId();
            try {
                String pin;
                try {
                    docker.startContainerCmd(container).exec();
                    assertThatThrownBy(() -> images.capture(source, id)).isInstanceOf(ConflictException.class);
                    assertThat(new ProcessBuilder("docker", "exec", container, "sh", "-c", "echo synthetic >/payload")
                            .start().waitFor()).isZero();
                    docker.stopContainerCmd(container).withTimeout(2).exec();
                    pin = images.capture(source, id);
                } finally {
                    docker.removeContainerCmd(container).withForce(true).exec();
                }
                assertThat(images.resolve(id)).isEqualTo(pin);
                var check = new ProcessBuilder("docker", "run", "--rm", "--network", "none", "--entrypoint",
                        "/bin/cat", pin, "/payload").start();
                assertThat(check.waitFor()).isZero();
                assertThat(check.inputReader().readLine()).isEqualTo("synthetic");
            } finally {
                images.delete(id);
            }
        }
    }
}
