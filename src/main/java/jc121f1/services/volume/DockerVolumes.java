package jc121f1.services.volume;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.Volume;
import jc121f1.services.instance.exceptions.ConflictException;

import java.util.Map;

public final class DockerVolumes implements VolumeBackend {
    private static final String LABEL = "minicloud.volume-id";
    private final DockerClient docker;

    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "Injected dependencies are shared across requests.")
    public DockerVolumes(DockerClient docker) {
        this.docker = docker;
    }

    @Override
    public void create(String id) {
        docker.createVolumeCmd().withName(name(id)).withDriver("local").withLabels(Map.of(LABEL, id)).exec();
        verify(id);
    }

    private static String name(String id) {
        if (!id.matches("vol-[a-f0-9-]{36}")) {
            throw new IllegalArgumentException("Invalid volume identity");
        }
        return "MiniCloud-" + id;
    }

    private void verify(String id) {
        var volume = docker.inspectVolumeCmd(name(id)).exec();
        if (!name(id).equals(volume.getName()) || !"local".equals(volume.getDriver())
                || volume.getLabels() == null || !id.equals(volume.getLabels().get(LABEL))) {
            throw new ConflictException("Volume identity mismatch");
        }
    }

    public Bind mount(String id, String path) {
        verify(id);
        return new Bind(name(id), new Volume(path));
    }

    @Override
    public void delete(String id) {
        try {
            verify(id);
            docker.removeVolumeCmd(name(id)).exec();
        } catch (NotFoundException alreadyGone) {
            // Retry after Docker removal succeeded but the metadata deletion failed.
        }
    }
}
