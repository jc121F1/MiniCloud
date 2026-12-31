package jc121f1.services.instance.compute;

import jc121f1.model.instance.InstanceDiagnostics;
import jc121f1.model.instance.dao.Instance;

import java.time.Instant;

/** Backends that can read a bounded amount of process output. Callers must authorize the read first. */
public interface DiagnosticsReader {
    /** Returns at most tail records, none older than since when it is given. */
    InstanceDiagnostics readDiagnostics(Instance instance, int tail, Instant since);
}
