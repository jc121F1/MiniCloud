package jc121f1.services.volume;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.exception.DockerClientException;
import com.github.dockerjava.api.exception.DockerException;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.LogConfig;
import com.github.dockerjava.api.model.Mount;
import com.github.dockerjava.api.model.MountType;
import com.github.dockerjava.api.model.Volume;
import com.github.dockerjava.api.model.VolumeOptions;
import jc121f1.services.instance.exceptions.ConflictException;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class DockerVolumes implements VolumeBackend {
    private static final Map<String, String> OPTIONS = Map.of("size", Long.toString(AttachmentCatalog.VOLUME_BYTES));
    private static final String LABEL = "minicloud.volume-id";
    private static final String HELPER = "busybox@sha256:47e8a8e752c64dd4f9135800f970f5a666ad53e2d3fea8e2fba8eea4ebe6fb1a";
    private static final String DESTINATION = "minicloud.copy-destination";
    private static final String COPY = """
            existing=$(find /target -mindepth 1 -print) && test -z "$existing" &&
            special=$(find /source ! -type f ! -type d -print) && test -z "$special" &&
            cp -a /source/. /target/ && diff -qr /source /target
            """;
    private final DockerClient docker;

    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "Injected dependencies are shared across requests.")
    public DockerVolumes(DockerClient docker) {
        this.docker = docker;
    }

    @Override
    public void requireCapacitySupport() {
        if (!Boolean.getBoolean("minicloud.storage.qualified")) {
            throw new ConflictException("Docker volume quotas require host qualification");
        }
    }

    @Override
    public void requireRecoverySupport() {
        requireCapacitySupport();
        if (!Boolean.getBoolean("minicloud.recovery.synthetic")) {
            throw new ConflictException("Recovery requires an isolated synthetic profile");
        }
    }

    @Override
    public void create(String id) {
        requireCapacitySupport();
        try {
            docker.createVolumeCmd().withName(name(id)).withDriver("local").withDriverOpts(OPTIONS)
                    .withLabels(Map.of(LABEL, id)).exec();
        } catch (DockerException failure) {
            throw new ConflictException("Bounded volume creation failed. Inspect and delete the pending reservation");
        }
        verify(id, true);
    }

    private static String name(String id) {
        if (!id.matches("(?:vol|snap)-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")) {
            throw new IllegalArgumentException("Invalid volume identity");
        }
        return "MiniCloud-" + id;
    }

    private void verify(String id, boolean bounded) {
        var volume = docker.inspectVolumeCmd(name(id)).exec();
        if (bounded && !OPTIONS.equals(volume.getOptions())) {
            throw new ConflictException("Required Docker volume size option missing or changed");
        }
        if (!name(id).equals(volume.getName()) || !"local".equals(volume.getDriver())
                || volume.getLabels() == null || !id.equals(volume.getLabels().get(LABEL))) {
            throw new ConflictException("Volume identity mismatch");
        }
    }

    public Bind mount(String id, String path) {
        if (!id.startsWith("vol-")) {
            throw new ConflictException("Only restored volumes can be attached");
        }
        requireCapacitySupport();
        verify(id, true);
        return new Bind(name(id), new Volume(path));
    }

    private static Mount copyMount(String id, String target, boolean readOnly) {
        return new Mount().withType(MountType.VOLUME).withSource(name(id)).withTarget(target)
                .withReadOnly(readOnly).withVolumeOptions(new VolumeOptions().withNoCopy(true));
    }

    @Override
    public void copy(String sourceId, String destinationId) {
        requireCapacitySupport();
        if (sourceId.startsWith("vol-") == destinationId.startsWith("vol-")) {
            throw new ConflictException("Expected a snapshot and a volume");
        }
        try {
            runCopy(sourceId, destinationId);
        } catch (DockerClientException | DockerException failure) {
            throw new ConflictException("Copy unavailable or interrupted. Check the helper image and delete the pending reservation");
        }
    }

    private void runCopy(String sourceId, String destinationId) {
        verify(sourceId, true);
        verify(destinationId, true);
        var host = HostConfig.newHostConfig().withNetworkMode("none").withReadonlyRootfs(true)
                .withSecurityOpts(List.of("no-new-privileges")).withLogConfig(new LogConfig(LogConfig.LoggingType.NONE))
                .withCapDrop(Capability.ALL).withCapAdd(Capability.CHOWN, Capability.DAC_OVERRIDE,
                        Capability.FOWNER, Capability.FSETID)
                .withMemory(128L << 20).withPidsLimit(16L)
                .withMounts(List.of(copyMount(sourceId, "/source", true), copyMount(destinationId, "/target", false)));
        var container = docker.createContainerCmd(HELPER).withPlatform("linux/amd64")
                .withName("MiniCloud-copy-" + destinationId).withLabels(Map.of(DESTINATION, destinationId))
                .withHostConfig(host).withCmd("sh", "-c", COPY).exec().getId();
        try {
            // Docker can implicitly create missing named volumes. Recheck once both are pinned.
            verify(sourceId, true);
            verify(destinationId, true);
            docker.startContainerCmd(container).exec();
            var status = docker.waitContainerCmd(container).start().awaitStatusCode(90, TimeUnit.SECONDS);
            if (!Integer.valueOf(0).equals(status)) {
                throw new ConflictException("Copy failed. Delete the pending reservation");
            }
        } finally {
            removeHelper(container);
        }
    }

    private void removeHelper(String container) {
        try {
            docker.removeContainerCmd(container).withForce(true).exec();
        } catch (NotFoundException gone) {
            // Already removed.
        }
    }

    private void cleanupInterruptedCopy(String id) {
        try {
            var helper = docker.inspectContainerCmd("MiniCloud-copy-" + id).exec();
            var config = helper.getConfig();
            var labels = config == null ? null : config.getLabels();
            if (labels == null || !HELPER.equals(config.getImage()) || !id.equals(labels.get(DESTINATION))) {
                throw new ConflictException("Copy helper identity mismatch");
            }
            removeHelper(helper.getId());
        } catch (NotFoundException gone) {
            // No interrupted copy for this destination.
        }
    }

    @Override
    public void delete(String id) {
        String volumeName = name(id);
        cleanupInterruptedCopy(id);
        try {
            verify(id, false);
            docker.removeVolumeCmd(volumeName).exec();
        } catch (NotFoundException alreadyGone) {
            // Retry after Docker removal succeeded but the metadata deletion failed.
        }
    }
}
