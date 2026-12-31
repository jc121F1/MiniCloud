package jc121f1.model.instance;

import io.javalin.openapi.OpenApiRequired;

import java.util.List;

/**
 * What a principal with instance:ReadLogs may learn about one process. Outcome, exit code and entries come
 * from the container. Docker's own error text never appears here because it can describe the host.
 */
public record InstanceDiagnostics(@OpenApiRequired String instanceId,
                                  @OpenApiRequired Outcome outcome,
                                  Integer exitCode,
                                  @OpenApiRequired String guidance,
                                  @OpenApiRequired boolean logsAvailable,
                                  @OpenApiRequired boolean truncated,
                                  @OpenApiRequired List<LogEntry> entries) {
    public InstanceDiagnostics {
        entries = List.copyOf(entries);
    }

    /** An observation without readable logs. */
    public static InstanceDiagnostics withoutLogs(String instanceId, Outcome outcome, Integer exitCode) {
        return new InstanceDiagnostics(instanceId, outcome, exitCode, outcome.guidance, false, false, List.of());
    }

    public static InstanceDiagnostics withLogs(String instanceId, Outcome outcome, Integer exitCode,
                                               boolean truncated, List<LogEntry> entries) {
        return new InstanceDiagnostics(instanceId, outcome, exitCode, outcome.guidance, true, truncated, entries);
    }

    /** One stored log record, oldest first. The timestamp is Docker's RFC 3339 receive time in UTC. */
    public record LogEntry(String timestamp, @OpenApiRequired String stream, @OpenApiRequired String message) {
    }

    public enum Outcome {
        NOT_STARTED("The process has not started. Read the instance state and retry."),
        RUNNING("The process is running. Use readiness to decide whether the application is usable."),
        EXITED("The process ended. Check its last log entries and exit code."),
        OUT_OF_MEMORY("The process exceeded its memory limit. Create an instance with more memory."),
        START_FAILED("The command could not start. Check that command names an executable in the image."),
        NO_CONTAINER("No container exists for this instance. Read its state, then delete and recreate it if needed."),
        IMAGE_MISMATCH("The container does not match the pinned image, so its output is withheld.");

        private final String guidance;

        Outcome(String guidance) {
            this.guidance = guidance;
        }
    }
}
