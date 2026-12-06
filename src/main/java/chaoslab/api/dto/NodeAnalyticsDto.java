package chaoslab.api.dto;

import java.io.Serializable;

/**
 * Indicateurs analytiques par nœud issus des mesures réelles collectées.
 */
public record NodeAnalyticsDto(
        String nodeId,
        String state,
        String ipAddress,
        long pid,
        long lastHeartbeatTimestampMs,
        long elapsedSinceHeartbeatMs,
        long totalHeartbeatsReceived,
        int failureCount,
        long lastDetectionDurationMs,
        double availabilityPercent,
        boolean processRunning,
        boolean networkPartitioned,
        double latencyMs,
        long missingHeartbeatCount,
        double packetLossRatePercent,
        int reconnectionCount,
        double anomalyScore,
        String riskLevel,
        int activeTaskCount
) implements Serializable {

    public NodeAnalyticsDto(
            String nodeId,
            String state,
            String ipAddress,
            long pid,
            long lastHeartbeatTimestampMs,
            long elapsedSinceHeartbeatMs,
            long totalHeartbeatsReceived,
            int failureCount,
            long lastDetectionDurationMs,
            double availabilityPercent,
            boolean processRunning,
            boolean networkPartitioned) {
        this(
                nodeId, state, ipAddress, pid, lastHeartbeatTimestampMs, elapsedSinceHeartbeatMs,
                totalHeartbeatsReceived, failureCount, lastDetectionDurationMs, availabilityPercent,
                processRunning, networkPartitioned,
                -1.0, 0L, 0.0, 0, -1.0, "LOW", 0
        );
    }
}
