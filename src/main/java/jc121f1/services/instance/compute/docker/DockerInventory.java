package jc121f1.services.instance.compute.docker;

import com.github.dockerjava.api.model.Container;
import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.dao.DockerContainer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A completed list-all response. Ambiguous identities must never be treated as missing. */
public record DockerInventory(Map<String, DockerContainer> owned, Set<String> blocked) {
    public DockerInventory {
        owned = Map.copyOf(owned);
        blocked = Set.copyOf(blocked);
    }

    public static DockerInventory from(List<Container> containers) {
        Map<String, DockerContainer> owned = new HashMap<>();
        Set<String> blocked = new HashSet<>();
        String prefix = "/MiniCloud-";
        for (Container container : containers) {
            String label = container.getLabels() == null ? null
                    : container.getLabels().get(DockerComputeBackend.INSTANCE_LABEL_KEY);
            boolean canonical = false;
            if (container.getNames() == null) {
                throw new IllegalStateException("Incomplete Docker inventory");
            }
            for (String name : container.getNames()) {
                if (name.startsWith(prefix)) {
                    String suffix = name.substring(prefix.length());
                    if (suffix.equals(label)) {
                        canonical = true;
                    } else {
                        blocked.add(suffix);
                    }
                }
            }
            if (label == null || label.isBlank()) {
                continue;
            }
            ComputeStatus status = switch (container.getState()) {
                case "running" -> ComputeStatus.RUNNING;
                case "created", "exited" -> ComputeStatus.STOPPED;
                default -> null;
            };
            if (!canonical || container.getId() == null || container.getId().isBlank()
                    || status == null || owned.containsKey(label)) {
                blocked.add(label);
                continue;
            }
            owned.put(label, DockerContainer.builder().id(container.getId()).instanceId(label)
                    .name(prefix + label).imageId(container.getImageId()).status(status).build());
        }
        owned.keySet().removeAll(blocked);
        return new DockerInventory(owned, blocked);
    }
}
