package chaoslab.monitoring;

import java.io.Serializable;

/**
 * Échantillon horodaté de télémétrie réelle collectée par le coordinateur pour un nœud.
 * Une valeur négative (-1.0) indique que la métrique n'est pas disponible sur ce nœud.
 */
public record NodeMetricSample(
        String nodeId,
        long timestampMs,
        long heartbeatIntervalMs,
        double latencyMs,
        long missingHeartbeatCount,
        int reconnectionCount,
        double packetLossRatePercent,
        double cpuUsagePercent,
        double memoryUsagePercent,
        long uptimeMs,
        String state,
        int failureCount,
        double anomalyScore,
        String riskLevel
) implements Serializable {
}
