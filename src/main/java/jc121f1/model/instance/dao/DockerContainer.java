package jc121f1.model.instance.dao;

import jc121f1.model.instance.ComputeStatus;
import lombok.Builder;
import lombok.Getter;

@Builder(toBuilder = true)
@Getter
public class DockerContainer {
    private final String id;
    private final String name;
    private final String instanceId;
    private final String imageId;
    private final boolean awaitingPinCheck;
    private final ComputeStatus status;

    /** Docker container IDs are immutable. Only trust this ID for the build observed with it. */
    public DockerContainer checkedFor(Instance instance) {
        String pin = instance.imageDigest();
        if (status == ComputeStatus.IMAGE_MISMATCH) {
            return this;
        }
        if (pin == null || pin.equals(imageId)) {
            return awaitingPinCheck ? toBuilder().awaitingPinCheck(false).build() : this;
        }
        return toBuilder().status(ComputeStatus.IMAGE_MISMATCH).build();
    }
}
