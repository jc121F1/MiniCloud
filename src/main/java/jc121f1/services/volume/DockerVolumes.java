package jc121f1.services.volume;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.Volume;
import jc121f1.services.instance.exceptions.ConflictException;

import java.util.Map;

public final class DockerVolumes implements VolumeBackend {
    private static final Map<String, String> OPTIONS = Map.of("size", Long.toString(AttachmentCatalog.VOLUME_BYTES));
    private static final String LABEL = "minicloud.volume-id";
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
    public void create(String id) {
        requireCapacitySupport();
        try {
            docker.createVolumeCmd().withName(name(id)).withDriver("local").withDriverOpts(OPTIONS)
                    .withLabels(Map.of(LABEL, id)).exec();
        } catch (com.github.dockerjava.api.exception.DockerException failure) {
            throw new ConflictException("Bounded volume creation failed. Inspect and delete the pending reservation");
        }
        verify(id, true);
    }

    private static String name(String id) {
        if (!id.matches("vol-[a-f0-9-]{36}")) {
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
        requireCapacitySupport();
        verify(id, true);
        return new Bind(name(id), new Volume(path));
    }

    @Override
    public void delete(String id) {
        try {
            verify(id, false);
            docker.removeVolumeCmd(name(id)).exec();
        } catch (NotFoundException alreadyGone) {
            // Retry after Docker removal succeeded but the metadata deletion failed.
        }
    }
}
