package jc121f1.services.instance.compute;

import jc121f1.model.instance.ComputeStatus;

/** Propose a loopback TCP port. The store then reserves it atomically with the instance. */
public interface PortAllocator {
    int selectHostPort(Integer requested);

    /** A running workload was inspected successfully but lacks the exact allocated binding. */
    final class PublicationMismatch extends ComputeOutcomeException {
        private static final long serialVersionUID = 1L;

        public PublicationMismatch() {
            super("Published port does not match allocation", null, null);
        }
    }

    /** A confirmed bind conflict after the container was created but before it could run. */
    final class BindConflict extends ComputeOutcomeException {
        private static final long serialVersionUID = 1L;

        public BindConflict() {
            super("Host port is already in use", ComputeStatus.STOPPED, null);
        }
    }
}
