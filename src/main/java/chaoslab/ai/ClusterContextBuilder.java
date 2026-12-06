package chaoslab.ai;

import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.model.NodeInfo;
import chaoslab.persistence.IncidentRecord;
import chaoslab.task.DistributedTask;
import chaoslab.util.TimeFormatter;

import java.util.List;
import java.util.Locale;

/**
 * Formate le {@link ClusterContext} en un résumé textuel strictement factuel,
 * contenant uniquement les métriques opérationnelles nécessaires à l'analyse IA.
 */
public final class ClusterContextBuilder {

    private ClusterContextBuilder() {
    }

    public static String toFactualPromptContext(ClusterContext ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== ÉTAT DU CLUSTER CHAOSLAB 2.0 (")
                .append(TimeFormatter.formatTimestamp(ctx.capturedAtMs())).append(") ===\n");
        sb.append("Simulation active : ").append(ctx.simulationRunning()).append('\n');
        if (ctx.detectorConfig() != null) {
            sb.append("Seuils détecteur : intervalle=").append(ctx.detectorConfig().getHeartbeatIntervalMs())
                    .append(" ms, SUSPECT=").append(ctx.detectorConfig().getSuspectThresholdMs())
                    .append(" ms, FAILED=").append(ctx.detectorConfig().getFailedThresholdMs()).append(" ms\n");
        }
        sb.append("Disponibilité moyenne cluster : ")
                .append(ctx.clusterAvailabilityPercent() >= 0.0
                        ? String.format(Locale.ROOT, "%.1f%%", ctx.clusterAvailabilityPercent()) : "Indisponible")
                .append(" | MTTD : ").append(ctx.mttdMs() >= 0.0 ? String.format(Locale.ROOT, "%.0f ms", ctx.mttdMs()) : "—")
                .append(" | MTTR : ").append(ctx.mttrMs() >= 0.0 ? String.format(Locale.ROOT, "%.0f ms", ctx.mttrMs()) : "—")
                .append("\n\n--- NŒUDS ---\n");

        for (NodeInfo n : ctx.nodes()) {
            sb.append(String.format(Locale.ROOT,
                    "%s: state=%s, processRunning=%s, partitioned=%s, pid=%s, latency=%s, loss=%.1f%%, failures=%d, avail=%s, tasks=%d\n",
                    n.getNodeId(),
                    n.getState().name(),
                    n.isProcessRunning(),
                    n.isNetworkPartitioned(),
                    n.getPid() > 0 ? n.getPid() : "—",
                    n.getLatencyMs() >= 0.0 ? String.format(Locale.ROOT, "%.0fms", n.getLatencyMs()) : "Indisp.",
                    n.getPacketLossRatePercent(),
                    n.getFailureCount(),
                    n.getAvailabilityPercent() >= 0.0 ? String.format(Locale.ROOT, "%.1f%%", n.getAvailabilityPercent()) : "—",
                    n.getActiveTaskCount()
            ));
        }

        sb.append("\n--- ML ISOLATION FOREST & RISQUES ---\n");
        for (AnomalyDetectionResult a : ctx.anomalies()) {
            sb.append(a.nodeId()).append(": verdict=").append(a.verdict())
                    .append(", score=").append(a.anomalyScore() >= 0 ? String.format(Locale.ROOT, "%.3f", a.anomalyScore()) : "LEARNING")
                    .append(", contributeurs=").append(a.contributingMetrics()).append('\n');
        }
        for (NodeRiskAssessment r : ctx.risks()) {
            sb.append(r.nodeId()).append(": risk=").append(r.riskLevel())
                    .append(" (").append(String.format(Locale.ROOT, "%.0f/100", r.riskScore()))
                    .append("), confiance=").append(r.modelConfidence()).append('\n');
        }

        sb.append("\n--- INCIDENTS RÉCENTS (max 15) ---\n");
        List<IncidentRecord> incidents = ctx.recentIncidents();
        int incLimit = Math.min(15, incidents.size());
        if (incLimit == 0) {
            sb.append("Aucun incident enregistré.\n");
        } else {
            for (int i = 0; i < incLimit; i++) {
                IncidentRecord inc = incidents.get(i);
                sb.append(TimeFormatter.formatTimestamp(inc.timestampMs()))
                        .append(" [").append(inc.nodeId()).append("] ")
                        .append(inc.eventType()).append(" : ").append(inc.message()).append('\n');
            }
        }

        sb.append("\n--- TÂCHES DISTRIBUÉES (max 10) ---\n");
        List<DistributedTask> tasks = ctx.tasks();
        int taskLimit = Math.min(10, tasks.size());
        if (taskLimit == 0) {
            sb.append("Aucune tâche soumise.\n");
        } else {
            for (int i = 0; i < taskLimit; i++) {
                DistributedTask t = tasks.get(i);
                sb.append(t.taskId()).append(" (").append(t.taskType()).append(") node=").append(t.assignedNodeId())
                        .append(" status=").append(t.status()).append(" retries=").append(t.retryCount()).append('\n');
            }
        }
        return sb.toString();
    }
}
