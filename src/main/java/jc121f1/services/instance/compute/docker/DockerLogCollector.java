package jc121f1.services.instance.compute.docker;

import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.StreamType;
import jc121f1.model.instance.InstanceDiagnostics.LogEntry;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Keeps the newest records within both limits, however much Docker sends. */
final class DockerLogCollector extends ResultCallback.Adapter<Frame> {
    static final int MAX_BYTES = 256 * 1024;

    private record Stored(LogEntry entry, int bytes) { }

    private final Deque<Stored> stored = new ArrayDeque<>();
    private final int tail;
    private final Instant since;
    private int bytes;
    private boolean truncated;

    DockerLogCollector(int tail, Instant since) {
        this.tail = tail;
        this.since = since;
    }

    @Override
    public synchronized void onNext(Frame frame) {
        String record = new String(frame.getPayload(), StandardCharsets.UTF_8);
        String timestamp = null;
        int separator = record.indexOf(' ');
        if (separator > 0) {
            try {
                Instant received = Instant.parse(record.substring(0, separator));
                // Docker accepts whole seconds only.
                if (since != null && received.isBefore(since)) {
                    return;
                }
                timestamp = record.substring(0, separator);
                record = record.substring(separator + 1);
            } catch (DateTimeParseException unstamped) {
                // Keep the whole record.
            }
        }
        if (record.endsWith("\n")) {
            record = record.substring(0, record.length() - (record.endsWith("\r\n") ? 2 : 1));
        }
        String stream = frame.getStreamType() == StreamType.STDERR ? "stderr" : "stdout";
        stored.addLast(new Stored(new LogEntry(timestamp, stream, record), frame.getPayload().length));
        bytes += frame.getPayload().length;
        while (stored.size() > tail || bytes > MAX_BYTES) {
            bytes -= stored.removeFirst().bytes();
            truncated = true;
        }
    }

    synchronized boolean truncated() {
        return truncated;
    }

    synchronized List<LogEntry> entries() {
        return stored.stream().map(Stored::entry).toList();
    }
}
