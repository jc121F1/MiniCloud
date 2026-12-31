package jc121f1.services.volume;

public interface VolumeBackend {
    void requireCapacitySupport();
    void requireRecoverySupport();
    void create(String id);
    void copy(String sourceId, String destinationId);
    void delete(String id);
}
