package jc121f1.services.volume;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.InspectImageResponse;
import com.github.dockerjava.api.exception.DockerException;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.ContainerConfig;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.compute.docker.DockerInventory;
import jc121f1.services.instance.exceptions.ConflictException;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static jc121f1.services.instance.compute.docker.DockerComputeBackend.INSTANCE_LABEL_KEY;

/** Local synthetic fixtures only. The catalog owns authorization, reservation and lifecycle exclusion. */
public final class DockerImages {
    public static final String IMAGE_LABEL = "minicloud.image-id";
    private static final String REPOSITORY = "minicloud-mc016";
    private static final String BASE = "busybox@sha256:47e8a8e752c64dd4f9135800f970f5a666ad53e2d3fea8e2fba8eea4ebe6fb1a";
    private static final long LIMIT = 64L * 1024 * 1024;
    private final DockerClient docker;

    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "Injected Docker client shared by services.")
    public DockerImages(DockerClient docker) {
        this.docker = docker;
    }

    private static String tag(String id) {
        if (id == null || !id.matches("img-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            throw new IllegalArgumentException("Invalid image identity");
        }
        return REPOSITORY + ":" + id;
    }

    private static void require(boolean ok) {
        if (!ok) {
            throw new ConflictException("Unsupported synthetic image source, size or identity");
        }
    }

    private static void checkSource(Instance source) {
        require(source.state() == InstanceState.STOPPED && BASE.equals(source.image())
                && Boolean.TRUE.equals(source.imageExplicit()) && source.imageDigest() != null
                && source.imageDigest().matches("sha256:[0-9a-f]{64}")
                && "/bin/sleep".equals(source.command()) && source.args().equals(List.of("900"))
                && source.env().isEmpty() && source.tags().isEmpty()
                && source.volumeId() == null && source.mountPath() == null && source.networkId() == null
                && source.keyPairId() == null && source.launchPublicKey() == null
                && source.containerPort() == null && source.hostPort() == null && source.assignedHostPort() == null);
    }

    private static void checkConfig(ContainerConfig config) {
        var volumes = config == null ? null : config.getVolumes();
        require(config != null && Arrays.equals(config.getEntrypoint(), new String[]{"/bin/sleep"})
                && Arrays.equals(config.getCmd(), new String[]{"900"})
                && Arrays.equals(config.getEnv(), new String[]{"PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"})
                && config.getHealthcheck() == null
                && (volumes == null || volumes.isEmpty()));
    }

    private static void checkSize(Long bytes) {
        require(bytes != null && bytes > 0 && bytes <= LIMIT);
    }

    private String stoppedContainer(Instance source) {
        var inventory = DockerInventory.from(docker.listContainersCmd().withShowAll(true).exec());
        var owned = inventory.owned().get(source.id());
        if (owned == null || inventory.blocked().contains(source.id()) || owned.getStatus() != ComputeStatus.STOPPED) {
            throw new ConflictException("Stopped container unavailable");
        }
        var container = docker.inspectContainerCmd(owned.getId()).withSize(true).exec();
        var mounts = container.getMounts();
        require(owned.getId().equals(container.getId()) && owned.getName().equals(container.getName())
                && source.imageDigest().equals(container.getImageId())
                && source.imageDigest().equals(docker.inspectImageCmd(BASE).exec().getId())
                && container.getState() != null && "exited".equals(container.getState().getStatus())
                && Boolean.FALSE.equals(container.getState().getRunning())
                && mounts != null && mounts.isEmpty()
                && container.getHostConfig() != null && Boolean.FALSE.equals(container.getHostConfig().getPrivileged())
                && ("bridge".equals(container.getHostConfig().getNetworkMode())
                    || "default".equals(container.getHostConfig().getNetworkMode())));
        checkConfig(container.getConfig());
        require(Map.of(INSTANCE_LABEL_KEY, source.id()).equals(container.getConfig().getLabels()));
        checkSize(container.getSizeRootFs());
        return owned.getId();
    }

    public String capture(Instance source, String id) {
        checkSource(source);
        try {
            String existing = null;
            try {
                existing = verified(id, source.id());
            } catch (NotFoundException absent) {
                // Only a missing tag permits commit. Never overwrite an earlier capture after a lost response.
            }
            if (existing != null) {
                return existing;
            }
            String committed = docker.commitCmd(stoppedContainer(source)).withRepository(REPOSITORY).withTag(id)
                    .withLabels(Map.of(IMAGE_LABEL, id, INSTANCE_LABEL_KEY, source.id())).exec();
            String pin = verified(id, source.id());
            require(pin.equals(committed));
            return pin;
        } catch (DockerException unavailable) {
            throw new ConflictException("Synthetic image capture unavailable");
        }
    }

    private InspectImageResponse ownedImage(String id) {
        var image = docker.inspectImageCmd(tag(id)).exec();
        var pin = image.getId();
        var labels = labels(image);
        require(pin != null && pin.matches("sha256:[0-9a-f]{64}") && id.equals(labels.get(IMAGE_LABEL)));
        return image;
    }

    private static Map<String, String> labels(InspectImageResponse image) {
        var config = image.getConfig();
        var labels = config == null ? null : config.getLabels();
        if (labels == null) {
            throw new ConflictException("Image identity missing");
        }
        return labels;
    }

    private String verified(String id, String sourceId) {
        var image = ownedImage(id);
        checkSize(image.getSize());
        checkConfig(image.getConfig());
        if (sourceId != null) {
            require(sourceId.equals(labels(image).get(INSTANCE_LABEL_KEY)));
        }
        return image.getId();
    }

    public String resolve(String id) {
        try {
            return verified(id, null);
        } catch (DockerException unavailable) {
            throw new ConflictException("Local synthetic image unavailable");
        }
    }

    public void delete(String id) {
        try {
            // Also allow cleanup of oversized commits that failed post-commit verification.
            ownedImage(id);
            docker.removeImageCmd(tag(id)).withNoPrune(true).exec();
        } catch (NotFoundException alreadyGone) {
            // Retry after a lost Docker or metadata response.
        } catch (DockerException unavailable) {
            throw new ConflictException("Synthetic image removal unavailable");
        }
    }
}
