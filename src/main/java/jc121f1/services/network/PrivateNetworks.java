package jc121f1.services.network;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.HealthCheck;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.Network;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * One isolated internal bridge per endpoint, with no shared data plane by default.
 * A TCP grant adds a narrow application relay, never a router or a published port.
 * The trusted Docker host is outside this boundary. Single-controller mutations are serialized.
 */
public final class PrivateNetworks {
    private static final Object LOCK = new Object();
    private static final String NETWORK = "minicloud.private.network";
    private static final String ENDPOINT = "minicloud.private.endpoint";
    private static final String SOURCE = "minicloud.private.source";
    private static final String TARGET = "minicloud.private.target";
    private static final String PORT = "minicloud.private.port";
    private static final String IMAGE = "eclipse-temurin:25-jdk";
    private final DockerClient docker;

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Docker client is shared with the compute backend.")
    public PrivateNetworks(DockerClient docker) {
        this.docker = Objects.requireNonNull(docker);
    }

    public String ensureBridge(String networkId, String instanceId) {
        synchronized (LOCK) {
            try {
                return bridge(networkId, instanceId).getId();
            } catch (NotFoundException absent) {
                return docker.createNetworkCmd().withName(bridgeName(instanceId)).withDriver("bridge")
                        .withInternal(true).withCheckDuplicate(true)
                        .withLabels(Map.of(NETWORK, networkId, ENDPOINT, instanceId)).exec().getId();
            }
        }
    }

    private static String bridgeName(String instanceId) {
        if (!instanceId.matches("i-[a-zA-Z0-9-]{1,48}")) {
            throw new IllegalArgumentException("Invalid private endpoint");
        }
        return "mc-private-" + instanceId;
    }

    private Network bridge(String networkId, String instanceId) {
        String name = bridgeName(instanceId);
        Network net = docker.inspectNetworkCmd().withNetworkId(name).exec();
        if (!name.equals(net.getName()) || !"bridge".equals(net.getDriver()) || !Boolean.TRUE.equals(net.getInternal())
                || net.getLabels() == null || !networkId.equals(net.getLabels().get(NETWORK))
                || !instanceId.equals(net.getLabels().get(ENDPOINT))) {
            throw new IllegalStateException("Private bridge ownership mismatch");
        }
        return net;
    }

    public String address(String networkId, String instanceId) {
        var network = bridge(networkId, instanceId);
        var workload = docker.inspectContainerCmd("MiniCloud-" + instanceId).exec();
        var links = workload.getNetworkSettings().getNetworks();
        var link = links.getOrDefault(network.getName(), links.get(network.getId()));
        var labels = workload.getConfig().getLabels();
        String address = link == null ? null : link.getIpAddress();
        if (links.size() != 1 || labels == null || !instanceId.equals(labels.get(DockerComputeBackend.INSTANCE_LABEL_KEY))
                || !Boolean.TRUE.equals(workload.getState().getRunning()) || link == null
                || !network.getId().equals(link.getNetworkID()) || address == null
                || address.isBlank()) {
            throw new IllegalStateException("Private endpoint is not running on its dedicated bridge");
        }
        return address;
    }

    /** Returns the service DNS name on the source bridge. The destination port is unchanged. */
    public String allow(String networkId, String sourceId, String targetId, int port) {
        synchronized (LOCK) {
            Rule rule = new Rule(networkId, sourceId, targetId, port);
            address(networkId, sourceId);
            address(networkId, targetId);
            var existing = find(rule);
            if (existing != null) {
                if (Boolean.TRUE.equals(existing.getState().getRunning())) {
                    awaitReady(existing.getId());
                    return rule.name();
                }
                remove(existing.getId());
            }
            String image = docker.inspectImageCmd(IMAGE).exec().getId();
            if (image == null || !image.matches("sha256:[a-f0-9]{64}")) {
                throw new IllegalStateException("Missing local relay image ID");
            }
            var host = HostConfig.newHostConfig().withNetworkMode(bridgeName(sourceId))
                    .withCapDrop(Capability.ALL).withSecurityOpts(List.of("no-new-privileges"))
                    .withReadonlyRootfs(true).withTmpFs(Map.of("/tmp", "rw,noexec,nosuid,nodev,size=8m,mode=1777"))
                    .withSysctls(Map.of("net.ipv4.ip_forward", "0", "net.ipv4.ip_unprivileged_port_start", "0"))
                    .withMemory(128L * 1024 * 1024).withPidsLimit(64L).withNanoCPUs(500_000_000L);
            String id = docker.createContainerCmd(image).withName(rule.name()).withLabels(rule.labels())
                    .withUser("65534:65534").withHostConfig(host)
                    .withHealthcheck(new HealthCheck().withTest(List.of("CMD", "test", "-f", "/tmp/ready"))
                            .withInterval(TimeUnit.SECONDS.toNanos(1)))
                    .withEntrypoint("/bin/sh", "-ec")
                    .withCmd(launcher(), "relay", "MiniCloud-" + sourceId, "MiniCloud-" + targetId,
                            Integer.toString(port)).exec().getId();
            try {
                docker.connectToNetworkCmd().withNetworkId(bridgeName(targetId)).withContainerId(id).exec();
                docker.startContainerCmd(id).exec();
                awaitReady(id);
                return rule.name();
            } catch (RuntimeException failure) {
                remove(id);
                throw failure;
            }
        }
    }

    private static String launcher() {
        // Ship only our standalone compiled class. No host mounts, build tools or user-supplied scripts.
        try (var bytes = Objects.requireNonNull(RuleRelay.class.getResourceAsStream("RuleRelay.class"))) {
            return "cd /tmp; mkdir -p jc121f1/services/network; echo "
                    + Base64.getEncoder().encodeToString(bytes.readAllBytes())
                    + " | base64 -d > jc121f1/services/network/RuleRelay.class;"
                    + " exec java -XX:ActiveProcessorCount=2 -Xmx32m -cp /tmp jc121f1.services.network.RuleRelay \"$@\"";
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot load trusted relay", failure);
        }
    }

    private void awaitReady(String id) {
        long start = System.nanoTime();
        while (System.nanoTime() - start < TimeUnit.SECONDS.toNanos(15)) {
            var state = docker.inspectContainerCmd(id).exec().getState();
            if (!Boolean.TRUE.equals(state.getRunning())) {
                break;
            }
            if (state.getHealth() != null && "healthy".equals(state.getHealth().getStatus())) {
                return;
            }
            try {
                Thread.sleep(150);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException("Private relay did not become ready");
    }

    public void revoke(String networkId, String sourceId, String targetId, int port) {
        synchronized (LOCK) {
            var relay = find(new Rule(networkId, sourceId, targetId, port));
            if (relay != null) {
                remove(relay.getId());
            }
        }
    }

    private InspectContainerResponse find(Rule rule) {
        try {
            var relay = docker.inspectContainerCmd(rule.name()).exec();
            var labels = relay.getConfig().getLabels();
            if (labels == null || !("/" + rule.name()).equals(relay.getName())
                    || !labels.entrySet().containsAll(rule.labels().entrySet())) {
                throw new IllegalStateException("Private relay ownership mismatch");
            }
            return relay;
        } catch (NotFoundException absent) {
            return null;
        }
    }

    private void remove(String id) {
        try {
            docker.removeContainerCmd(id).withForce(true).exec();
        } catch (NotFoundException gone) {
            // Idempotent after a lost removal response.
        }
    }

    public void removeBridge(String networkId, String instanceId) {
        synchronized (LOCK) {
            var candidates = docker.listContainersCmd().withShowAll(true).withLabelFilter(Map.of(NETWORK, networkId)).exec();
            for (var container : candidates) {
                var labels = container.getLabels();
                if (instanceId.equals(labels.get(SOURCE)) || instanceId.equals(labels.get(TARGET))) {
                    revoke(networkId, labels.get(SOURCE), labels.get(TARGET), Integer.parseInt(labels.get(PORT)));
                }
            }
            try {
                docker.removeNetworkCmd(bridge(networkId, instanceId).getId()).exec();
            } catch (NotFoundException gone) {
                // Already detached.
            }
        }
    }

    private record Rule(String network, String source, String target, int port) {
        Rule {
            if (source.equals(target) || port < 1 || port > 65535) {
                throw new IllegalArgumentException("Expected distinct endpoints and one valid TCP port");
            }
        }

        Map<String, String> labels() {
            return Map.of(NETWORK, network, SOURCE, source, TARGET, target, PORT, Integer.toString(port));
        }

        String name() {
            try {
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(
                        (network + "/" + source + "/" + target + "/" + port).getBytes(StandardCharsets.UTF_8));
                return "mc-rule-" + HexFormat.of().formatHex(hash, 0, 20);
            } catch (NoSuchAlgorithmException unavailable) {
                throw new IllegalStateException(unavailable);
            }
        }
    }
}
