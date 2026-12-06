package chaoslab.api.dto;

import java.io.Serializable;

/**
 * Indicateurs analytiques globaux calculés exclusivement à partir des données réelles du coordinateur.
 * La valeur -1.0 indique qu'aucune mesure suffisante n'a encore été observée.
 */
public record ClusterAnalyticsDto(
        int totalNodes,
        int activeNodes,
        int suspectNodes,
        int failedNodes,
        int recoveringNodes,
        int stoppedNodes,
        double clusterAvailabilityPercent,
        int totalFailures,
        int totalRecoveries,
        double averageDetectionTimeMs,
        long totalHeartbeatsReceived,
        long timestampMs,
        double averageRecoveryTimeMs,
        double heartbeatLossRatePercent,
        double averageLatencyMs,
        long totalMissingHeartbeats,
        int reassignedTasksCount,
        int totalAnomalies,
        int highRiskNodesCount
) implements Serializable {

    public ClusterAnalyticsDto(
            int totalNodes,
            int activeNodes,
            int suspectNodes,
            int failedNodes,
            int recoveringNodes,
            int stoppedNodes,
            double clusterAvailabilityPercent,
            int totalFailures,
            int totalRecoveries,
            double averageDetectionTimeMs,
            long totalHeartbeatsReceived,
            long timestampMs) {
        this(
                totalNodes, activeNodes, suspectNodes, failedNodes, recoveringNodes, stoppedNodes,
                clusterAvailabilityPercent, totalFailures, totalRecoveries, averageDetectionTimeMs,
                totalHeartbeatsReceived, timestampMs,
                -1.0, 0.0, -1.0, 0L, 0, 0, 0
        );
    }
}
