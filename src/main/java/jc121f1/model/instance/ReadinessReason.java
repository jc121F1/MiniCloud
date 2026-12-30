package jc121f1.model.instance;

/** Safe public codes only. Docker health logs and command output never enter responses. */
public enum ReadinessReason {
    HEALTHY("READY"),
    NO_HEALTH_CHECK("UNKNOWN"),
    OBSERVATION_UNAVAILABLE("UNKNOWN"),
    UNHEALTHY("NOT_READY"),
    STARTING("NOT_READY"),
    STOPPED("NOT_READY"),
    STOPPING("NOT_READY"),
    DELETING("NOT_READY"),
    FAILED("NOT_READY"),
    IMAGE_MISMATCH("NOT_READY"),
    PORT_MISMATCH("NOT_READY");

    private final String readiness;

    ReadinessReason(String readiness) {
        this.readiness = readiness;
    }

    public String readiness() {
        return readiness;
    }
}
