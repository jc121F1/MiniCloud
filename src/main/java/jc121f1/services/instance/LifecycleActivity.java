package jc121f1.services.instance;

import jc121f1.services.instance.exceptions.ConflictException;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Exclude live operations from the entire snapshot window, including asynchronous completions. */
final class LifecycleActivity {
    private final Map<String, Integer> active = new HashMap<>();
    private final Set<String> capturing = new HashSet<>();
    private Set<String> excluded;
    private String repairing;

    synchronized void beginCapture(String id) {
        if (active.containsKey(id)) {
            throw new ConflictException("Instance operation in progress");
        }
        enter(id);
        capturing.add(id);
    }

    synchronized void endCapture(String id) {
        capturing.remove(id);
        leave(id);
    }


    synchronized void enter(String id) {
        if (id.equals(repairing) || capturing.contains(id)) {
            throw new ConflictException("Instance reconciliation in progress");
        }
        active.merge(id, 1, Integer::sum);
        if (excluded != null) {
            excluded.add(id);
        }
    }

    synchronized void leave(String id) {
        active.computeIfPresent(id, (key, count) -> count == 1 ? null : count - 1);
    }

    synchronized void beginPass() {
        excluded = new HashSet<>(active.keySet());
    }

    synchronized boolean claim(String id) {
        if (excluded.contains(id)) {
            return false;
        }
        repairing = id;
        return true;
    }

    synchronized void release() {
        repairing = null;
    }

    synchronized void endPass() {
        excluded = null;
    }
}
