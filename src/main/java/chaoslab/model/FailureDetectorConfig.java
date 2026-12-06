package chaoslab.model;

import java.io.Serializable;

/**
 * Paramètres configurables de détection des pannes par timeout heartbeat.
 */
public final class FailureDetectorConfig implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final long DEFAULT_HEARTBEAT_INTERVAL_MS = 1000L;
    public static final long DEFAULT_SUSPECT_THRESHOLD_MS = 3000L;
    public static final long DEFAULT_FAILED_THRESHOLD_MS = 5000L;

    private final long heartbeatIntervalMs;
    private final long suspectThresholdMs;
    private final long failedThresholdMs;

    public FailureDetectorConfig() {
        this(DEFAULT_HEARTBEAT_INTERVAL_MS, DEFAULT_SUSPECT_THRESHOLD_MS, DEFAULT_FAILED_THRESHOLD_MS);
    }

    public FailureDetectorConfig(long heartbeatIntervalMs, long suspectThresholdMs, long failedThresholdMs) {
        if (heartbeatIntervalMs < 200L) {
            throw new IllegalArgumentException("L'intervalle heartbeat doit être >= 200 ms");
        }
        if (suspectThresholdMs <= heartbeatIntervalMs) {
            throw new IllegalArgumentException("Le seuil SUSPECT doit être strictement supérieur à l'intervalle heartbeat");
        }
        if (failedThresholdMs <= suspectThresholdMs) {
            throw new IllegalArgumentException("Le seuil FAILED doit être strictement supérieur au seuil SUSPECT");
        }
        this.heartbeatIntervalMs = heartbeatIntervalMs;
        this.suspectThresholdMs = suspectThresholdMs;
        this.failedThresholdMs = failedThresholdMs;
    }

    public long getHeartbeatIntervalMs() {
        return heartbeatIntervalMs;
    }

    public long getSuspectThresholdMs() {
        return suspectThresholdMs;
    }

    public long getFailedThresholdMs() {
        return failedThresholdMs;
    }

    @Override
    public String toString() {
        return "FailureDetectorConfig{interval=" + heartbeatIntervalMs + "ms, suspect="
                + suspectThresholdMs + "ms, failed=" + failedThresholdMs + "ms}";
    }
}
