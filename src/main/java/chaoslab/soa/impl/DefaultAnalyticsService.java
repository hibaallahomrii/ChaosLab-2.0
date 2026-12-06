package chaoslab.soa.impl;

import chaoslab.api.dto.ClusterAnalyticsDto;
import chaoslab.api.dto.NodeAnalyticsDto;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.ml.RiskLevel;
import chaoslab.model.ChaosEvent;
import chaoslab.model.CoordinatorSnapshot;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.soa.AnalyticsService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Implémentation SOA du service d'analytique, calculant exclusivement à partir des données observées
 * (MTTD, MTTR, perte heartbeats, latence, réaffectations, anomalies Isolation Forest et risque).
 */
@Service
public class DefaultAnalyticsService implements AnalyticsService {

    private final CoordinatorEngine engine;

    public DefaultAnalyticsService(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @Override
    public ClusterAnalyticsDto getClusterAnalytics() {
        CoordinatorSnapshot snapshot = engine.getSnapshot();
        List<NodeInfo> nodes = snapshot.getNodes();
        List<ChaosEvent> events = snapshot.getRecentEvents();

        int active = 0;
        int suspect = 0;
        int failed = 0;
        int recovering = 0;
        int stopped = 0;
        int totalFailures = 0;
        long totalHeartbeats = 0L;
        long totalMissing = 0L;
        double availabilitySum = 0.0;
        int availabilityCount = 0;
        double latencySum = 0.0;
        int latencyCount = 0;

        for (NodeInfo node : nodes) {
            switch (node.getState()) {
                case ACTIVE -> active++;
                case SUSPECT -> suspect++;
                case FAILED -> failed++;
                case RECOVERING -> recovering++;
                case STOPPED -> stopped++;
            }
            totalFailures += node.getFailureCount();
            totalHeartbeats += node.getTotalHeartbeatsReceived();
            totalMissing += node.getMissingHeartbeatCount();
            if (node.getAvailabilityPercent() >= 0.0) {
                availabilitySum += node.getAvailabilityPercent();
                availabilityCount++;
            }
            if (node.getLatencyMs() >= 0.0) {
                latencySum += node.getLatencyMs();
                latencyCount++;
            }
        }

        int totalRecoveries = 0;
        long detectionSum = 0L;
        int detectionCount = 0;
        for (ChaosEvent event : events) {
            if (event.getType() == NodeEventType.NODE_RECOVERED) {
                totalRecoveries++;
            }
            if (event.getType() == NodeEventType.NODE_FAILED && event.getDetectionDurationMs() >= 0L) {
                detectionSum += event.getDetectionDurationMs();
                detectionCount++;
            }
        }

        double historyMttd = engine.getMonitoringHistoryService().computeAverageDetectionTimeMs();
        double avgDetectionMs = historyMttd >= 0.0
                ? historyMttd
                : (detectionCount > 0 ? ((double) detectionSum / detectionCount) : -1.0);
        double avgRecoveryMs = engine.getMonitoringHistoryService().computeAverageRecoveryTimeMs();

        double clusterAvailability = availabilityCount > 0 ? (availabilitySum / availabilityCount) : -1.0;
        double avgLatency = latencyCount > 0 ? (latencySum / latencyCount) : -1.0;
        long expectedTotal = totalHeartbeats + totalMissing;
        double lossRate = expectedTotal > 0L ? (totalMissing * 100.0 / expectedTotal) : 0.0;

        int reassignedTasks = engine.getTaskManagementService().getSummary().totalReassignmentsCount();
        int totalAnomalies = 0;
        for (AnomalyDetectionResult a : engine.getRiskAssessmentEngine().getLatestAnomalies()) {
            if ("ANOMALY".equals(a.verdict())) {
                totalAnomalies++;
            }
        }
        int highRiskCount = 0;
        for (NodeRiskAssessment r : engine.getRiskAssessmentEngine().getLatestRisks()) {
            if (r.riskLevel() == RiskLevel.HIGH || r.riskLevel() == RiskLevel.CRITICAL) {
                highRiskCount++;
            }
        }

        return new ClusterAnalyticsDto(
                nodes.size(),
                active,
                suspect,
                failed,
                recovering,
                stopped,
                clusterAvailability,
                totalFailures,
                totalRecoveries,
                avgDetectionMs,
                totalHeartbeats,
                snapshot.getCoordinatorTimestampMs(),
                avgRecoveryMs,
                lossRate,
                avgLatency,
                totalMissing,
                reassignedTasks,
                totalAnomalies,
                highRiskCount
        );
    }

    @Override
    public List<NodeAnalyticsDto> getNodesAnalytics() {
        CoordinatorSnapshot snapshot = engine.getSnapshot();
        long now = snapshot.getCoordinatorTimestampMs();
        List<NodeAnalyticsDto> result = new ArrayList<>(snapshot.getNodes().size());

        for (NodeInfo info : snapshot.getNodes()) {
            long elapsed = info.getLastHeartbeatTimestampMs() > 0L
                    ? Math.max(0L, now - info.getLastHeartbeatTimestampMs())
                    : -1L;
            result.add(new NodeAnalyticsDto(
                    info.getNodeId(),
                    info.getState().name(),
                    info.getIpAddress(),
                    info.getPid(),
                    info.getLastHeartbeatTimestampMs(),
                    elapsed,
                    info.getTotalHeartbeatsReceived(),
                    info.getFailureCount(),
                    info.getLastDetectionDurationMs(),
                    info.getAvailabilityPercent(),
                    info.isProcessRunning(),
                    info.isNetworkPartitioned(),
                    info.getLatencyMs(),
                    info.getMissingHeartbeatCount(),
                    info.getPacketLossRatePercent(),
                    info.getReconnectionCount(),
                    info.getAnomalyScore(),
                    info.getRiskLevel(),
                    info.getActiveTaskCount()
            ));
        }
        return result;
    }
}
