package jc121f1.services.volume;

public interface VolumeBackend {
    void requireCapacitySupport();
    void create(String id);
    void delete(String id);
}
