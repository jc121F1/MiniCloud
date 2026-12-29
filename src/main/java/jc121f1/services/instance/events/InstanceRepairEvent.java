package jc121f1.services.instance.events;

import jc121f1.model.instance.ComputeStatus;
import jc121f1.model.instance.InstanceState;

/** A completed repair. Null intent denotes an orphan, null result denotes absent metadata. */
public record InstanceRepairEvent(String instanceId, InstanceState intent, ComputeStatus observed,
                                  InstanceState result, Action action) {
    public enum Action { QUARANTINE, RECREATE, START, STOP, COMPLETE, DELETE }
}
