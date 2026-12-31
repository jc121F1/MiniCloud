package jc121f1.mc014;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.ConnectToNetworkCmd;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.CreateNetworkCmd;
import com.github.dockerjava.api.command.CreateNetworkResponse;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.InspectNetworkCmd;
import com.github.dockerjava.api.command.RemoveContainerCmd;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.ContainerNetwork;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.Network;
import jc121f1.services.network.PrivateNetworks;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.Map;

class PrivateNetworksTest {
    private static final String IMAGE = "sha256:" + "1".repeat(64);
    private final DockerClient docker = Mockito.mock(DockerClient.class, Mockito.RETURNS_DEEP_STUBS);
    private final PrivateNetworks backend = new PrivateNetworks(docker);
    private final InspectNetworkCmd inspect = docker.inspectNetworkCmd();

    private void endpoint(String id) {
        String name = "mc-private-" + id;
        Network net = Mockito.mock(Network.class);
        Mockito.when(inspect.withNetworkId(name).exec()).thenReturn(net);
        Mockito.when(net.getName()).thenReturn(name);
        Mockito.when(net.getId()).thenReturn("bridge-" + id);
        Mockito.when(net.getInternal()).thenReturn(true);
        Mockito.when(net.getDriver()).thenReturn("bridge");
        Mockito.when(net.getLabels()).thenReturn(Map.of("minicloud.private.network", "n-a",
                "minicloud.private.endpoint", id));
        var node = docker.inspectContainerCmd("MiniCloud-" + id).exec();
        Mockito.when(node.getConfig().getLabels()).thenReturn(Map.of("minicloud.instance-id", id));
        Mockito.when(node.getState().getRunning()).thenReturn(true);
        Mockito.when(node.getNetworkSettings().getNetworks()).thenReturn(Map.of(name,
                new ContainerNetwork().withNetworkID("bridge-" + id).withIpv4Address("172.30.0.2")));
    }

    @Test
    void endpoint_is_internal_and_never_borrows_another_network() {
        Mockito.when(inspect.withNetworkId("mc-private-i-one").exec()).thenThrow(NotFoundException.class);
        CreateNetworkCmd create = Mockito.mock(CreateNetworkCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(docker.createNetworkCmd()).thenReturn(create);
        var response = Mockito.mock(CreateNetworkResponse.class);
        Mockito.when(response.getId()).thenReturn("new");
        Mockito.when(create.exec()).thenReturn(response);
        Assertions.assertThat(backend.ensureBridge("n-a", "i-one")).isEqualTo("new");
        Mockito.verify(create).withInternal(true);
        Mockito.verify(create).withDriver("bridge");
        Mockito.verify(create).withName("mc-private-i-one");
        Mockito.verify(docker, Mockito.never()).connectToNetworkCmd();
        endpoint("i-two");
        Assertions.assertThatThrownBy(() -> backend.ensureBridge("n-b", "i-two"))
                .isInstanceOf(IllegalStateException.class);
        Assertions.assertThatThrownBy(() -> backend.allow("n-b", "i-two", "i-one", 80))
                .isInstanceOf(IllegalStateException.class);
        Mockito.verify(docker, Mockito.never()).createContainerCmd(Mockito.anyString());
    }

    @Test
    void invalid_rule_has_no_docker_effect() {
        Mockito.clearInvocations(docker);
        for (int port : new int[]{-1, 0, 65536}) {
            Assertions.assertThatThrownBy(() -> backend.allow("n-a", "i-one", "i-two", port))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        Assertions.assertThatThrownBy(() -> backend.allow("n-a", "i-one", "i-one", 80))
                .isInstanceOf(IllegalArgumentException.class);
        Mockito.verifyNoInteractions(docker);
    }

    @Test
    void grant_uses_one_restricted_dual_homed_relay_and_revocation_removes_only_its_id() {
        endpoint("i-one");
        endpoint("i-two");
        Mockito.when(docker.inspectImageCmd("eclipse-temurin:25-jdk").exec().getId()).thenReturn(IMAGE);
        var relay = Mockito.mock(InspectContainerResponse.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(docker.inspectContainerCmd(Mockito.startsWith("mc-held-")).exec()).thenThrow(NotFoundException.class);
        Mockito.when(docker.listContainersCmd().withShowAll(true).withLabelFilter(Mockito.anyMap()).exec())
                .thenReturn(java.util.List.of());
        Mockito.when(docker.inspectContainerCmd(Mockito.startsWith("mc-rule-")).exec())
                .thenThrow(NotFoundException.class).thenReturn(relay);
        var create = Mockito.mock(CreateContainerCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(docker.createContainerCmd(IMAGE)).thenReturn(create);
        var result = new CreateContainerResponse();
        result.setId("relay");
        Mockito.when(create.exec()).thenReturn(result);
        var attach = Mockito.mock(ConnectToNetworkCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(docker.connectToNetworkCmd()).thenReturn(attach);
        var state = docker.inspectContainerCmd("relay").exec().getState();
        Mockito.when(state.getRunning()).thenReturn(true);
        Mockito.when(state.getHealth().getStatus()).thenReturn("healthy");
        String name = backend.allow("n-a", "i-one", "i-two", 8080);
        Mockito.verify(create).withName(name);
        Mockito.verify(create).withUser("65534:65534");
        Mockito.verify(create).withCmd(Mockito.anyString(), Mockito.eq("relay"), Mockito.eq("MiniCloud-i-one"),
                Mockito.eq("MiniCloud-i-two"), Mockito.eq("8080"));
        var host = ArgumentCaptor.forClass(HostConfig.class);
        Mockito.verify(create).withHostConfig(host.capture());
        Assertions.assertThat(host.getValue().getNetworkMode()).isEqualTo("mc-private-i-one");
        Assertions.assertThat(host.getValue().getCapDrop()).containsExactly(Capability.ALL);
        Assertions.assertThat(host.getValue().getPortBindings()).isNull();
        Assertions.assertThat(host.getValue().getReadonlyRootfs()).isTrue();
        Mockito.verify(attach).withNetworkId("mc-private-i-two");
        Mockito.verify(attach).withContainerId("relay");
        Mockito.when(relay.getName()).thenReturn("/" + name);
        Mockito.when(relay.getId()).thenReturn("relay");
        var remove = Mockito.mock(RemoveContainerCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(docker.removeContainerCmd("relay")).thenReturn(remove);
        Mockito.when(relay.getConfig().getLabels()).thenReturn(Map.of());
        Assertions.assertThatThrownBy(() -> backend.revoke("n-a", "i-one", "i-two", 8080))
                .isInstanceOf(IllegalStateException.class);
        Mockito.verifyNoInteractions(remove);
        Mockito.when(relay.getConfig().getLabels()).thenReturn(Map.of("minicloud.private.network", "n-a",
                "minicloud.private.source", "i-one", "minicloud.private.target", "i-two", "minicloud.private.port", "8080"));
        backend.revoke("n-a", "i-one", "i-two", 8080);
        Mockito.verify(remove).withForce(true);
        Mockito.verify(remove).exec();
    }
}
