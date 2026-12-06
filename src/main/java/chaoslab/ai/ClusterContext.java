package chaoslab.ai;

import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeInfo;
import chaoslab.persistence.IncidentRecord;
import chaoslab.task.DistributedTask;

import java.io.Serializable;
import java.util.List;

/**
 * Contexte factuel structuré transmis à l'assistant IA pour analyser le cluster sans rien inventer.
 */
public record ClusterContext(
        long capturedAtMs,
        boolean simulationRunning,
        FailureDetectorConfig detectorConfig,
        double clusterAvailabilityPercent,
        double mttdMs,
        double mttrMs,
        List<NodeInfo> nodes,
        List<AnomalyDetectionResult> anomalies,
        List<NodeRiskAssessment> risks,
        List<IncidentRecord> recentIncidents,
        List<DistributedTask> tasks
) implements Serializable {
}
