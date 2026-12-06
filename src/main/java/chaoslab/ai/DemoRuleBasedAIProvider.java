package chaoslab.ai;

import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.persistence.IncidentRecord;
import chaoslab.task.DistributedTask;
import chaoslab.util.ChaosConfig;
import chaoslab.util.TimeFormatter;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Fournisseur de repli local strictement factuel lorsque aucune clé API externe n'est configurée.
 *
 * <p>S'identifie explicitement comme mode démonstration basé sur des règles déterministes
 * et n'invente jamais de cause si les données observées sont insuffisantes.
 */
public final class DemoRuleBasedAIProvider implements AIProvider {

    public static final String MODE_HEADER =
            "[Mode Démonstration Local — Analyse factuelle sans API IA externe (aucune clé CHAOSLAB_AI_API_KEY configurée)]";

    @Override
    public String getProviderName() {
        return "DemoRuleBasedAIProvider (Local)";
    }

    @Override
    public boolean isExternalConfigured() {
        return false;
    }

    @Override
    public String ask(String userQuestion, ClusterContext context) {
        if (context == null) {
            return MODE_HEADER + "\nContexte du cluster indisponible pour le moment.";
        }
        String q = userQuestion == null ? "" : userQuestion.trim().toLowerCase(Locale.ROOT);

        // 1. Question ciblée sur un nœud spécifique (Node-1 .. Node-5)
        for (String nodeId : ChaosConfig.NODE_IDS) {
            if (q.contains(nodeId.toLowerCase(Locale.ROOT))) {
                return MODE_HEADER + "\n\n" + analyzeSpecificNode(nodeId, context);
            }
        }

        // 2. Anomalies ML
        if (q.contains("anomal")) {
            List<AnomalyDetectionResult> anomalies = context.anomalies().stream()
                    .filter(a -> "ANOMALY".equals(a.verdict()))
                    .toList();
            if (anomalies.isEmpty()) {
                return MODE_HEADER + "\n\nAucune anomalie active n'est détectée par Isolation Forest actuellement. "
                        + "Statut modèle : " + context.anomalies().stream().findFirst()
                        .map(AnomalyDetectionResult::confidenceNote).orElse("en attente.");
            }
            StringBuilder sb = new StringBuilder(MODE_HEADER).append("\n\nNœuds présentant des anomalies ML :\n");
            for (AnomalyDetectionResult a : anomalies) {
                sb.append("• ").append(a.nodeId())
                        .append(String.format(Locale.ROOT, " — score=%.3f — facteurs : %s\n",
                                a.anomalyScore(), String.join(", ", a.contributingMetrics())));
            }
            return sb.toString();
        }

        // 3. Nœud le plus risqué
        if (q.contains("risqu") || q.contains("danger") || q.contains("critique")) {
            NodeRiskAssessment top = context.risks().stream()
                    .max(Comparator.comparingDouble(NodeRiskAssessment::riskScore))
                    .orElse(null);
            if (top == null || top.riskScore() <= 0.0) {
                return MODE_HEADER + "\n\nTous les nœuds ont actuellement un score de risque nul ou minimal (LOW). "
                        + "Aucune dégradation mesurée ne distingue un nœud plus risqué.";
            }
            return MODE_HEADER + "\n\nNœud le plus risqué actuellement : **" + top.nodeId() + "**\n"
                    + "• Niveau de risque : " + top.riskLevel() + String.format(Locale.ROOT, " (%.0f/100)\n", top.riskScore())
                    + "• Confiance modèle : " + top.modelConfidence() + "\n"
                    + "• Facteurs observés : " + String.join(" ; ", top.factors());
        }

        // 4. Incidents des 5 dernières minutes
        if (q.contains("incident") || q.contains("résume") || q.contains("resume") || q.contains("historique")) {
            long cutoff = context.capturedAtMs() - (5L * 60_000L);
            List<IncidentRecord> recent = context.recentIncidents().stream()
                    .filter(inc -> inc.timestampMs() >= cutoff)
                    .limit(12)
                    .toList();
            if (recent.isEmpty()) {
                return MODE_HEADER + "\n\nAucun incident n'a été enregistré au cours des cinq dernières minutes.";
            }
            StringBuilder sb = new StringBuilder(MODE_HEADER)
                    .append("\n\nRésumé des ").append(recent.size()).append(" derniers incidents (fenêtre 5 min) :\n");
            for (IncidentRecord inc : recent) {
                sb.append("• ").append(TimeFormatter.formatTimestamp(inc.timestampMs()))
                        .append(" [").append(inc.nodeId()).append("] ")
                        .append(inc.eventType()).append(" — ").append(inc.message()).append('\n');
            }
            return sb.toString();
        }

        // 5. Disponibilité / statistiques
        if (q.contains("disponibilit") || q.contains("stat") || q.contains("mttd") || q.contains("mttr")) {
            long active = context.nodes().stream().filter(n -> n.getState() == NodeState.ACTIVE).count();
            long failed = context.nodes().stream().filter(n -> n.getState() == NodeState.FAILED).count();
            return MODE_HEADER + "\n\nÉtat réel de disponibilité du cluster :\n"
                    + "• Nœuds actifs : " + active + " / " + context.nodes().size() + " (en panne : " + failed + ")\n"
                    + "• Disponibilité moyenne : " + (context.clusterAvailabilityPercent() >= 0
                    ? String.format(Locale.ROOT, "%.1f %%", context.clusterAvailabilityPercent()) : "Indisponible (aucun nœud démarré)") + "\n"
                    + "• MTTD moyen : " + (context.mttdMs() >= 0 ? String.format(Locale.ROOT, "%.0f ms", context.mttdMs()) : "Aucune panne mesurée") + "\n"
                    + "• MTTR moyen : " + (context.mttrMs() >= 0 ? String.format(Locale.ROOT, "%.0f ms", context.mttrMs()) : "Aucune reprise mesurée");
        }

        // 6. Résilience / recommandations générales
        return MODE_HEADER + "\n\n" + buildGeneralDiagnostic(context);
    }

    private String analyzeSpecificNode(String nodeId, ClusterContext ctx) {
        NodeInfo info = ctx.nodes().stream().filter(n -> nodeId.equals(n.getNodeId())).findFirst().orElse(null);
        if (info == null) {
            return "Aucune donnée enregistrée pour " + nodeId + ".";
        }
        List<IncidentRecord> nodeIncidents = ctx.recentIncidents().stream()
                .filter(i -> nodeId.equals(i.nodeId()))
                .limit(5)
                .toList();
        NodeRiskAssessment risk = ctx.risks().stream().filter(r -> nodeId.equals(r.nodeId())).findFirst().orElse(null);

        StringBuilder sb = new StringBuilder();
        sb.append("Diagnostic factuel de **").append(nodeId).append("** :\n");
        sb.append("• État courant : ").append(info.getState())
                .append(" (processus actif=").append(info.isProcessRunning())
                .append(", perte réseau/partition=").append(info.isNetworkPartitioned()).append(")\n");
        sb.append("• Pannes cumulées : ").append(info.getFailureCount())
                .append(" | Heartbeats reçus : ").append(info.getTotalHeartbeatsReceived())
                .append(" | Manquants : ").append(info.getMissingHeartbeatCount()).append('\n');

        if (info.isNetworkPartitioned() && info.isProcessRunning()) {
            sb.append("• Cause observable : le processus JVM reste vivant (PID=")
                    .append(info.getPid()).append("), mais la communication UDP est coupée ou partitionnée.\n");
        } else if (info.getState() == NodeState.FAILED && !info.isProcessRunning()) {
            sb.append("• Cause observable : arrêt du processus JVM ou rupture totale d'émission UDP ; le délai FAILED (")
                    .append(ctx.detectorConfig() != null ? ctx.detectorConfig().getFailedThresholdMs() : 5000)
                    .append(" ms) a expiré.\n");
        } else if (info.getFailureCount() == 0 && nodeIncidents.isEmpty()) {
            sb.append("• Les données observées ne montrent aucune panne ni incident enregistré pour ")
                    .append(nodeId).append(" (impossible d'inventer une cause de défaillance inexistante).\n");
        }

        if (risk != null) {
            sb.append("• Risque : ").append(risk.riskLevel())
                    .append(String.format(Locale.ROOT, " (%.0f/100)", risk.riskScore()))
                    .append(" — ").append(String.join(" ; ", risk.factors())).append('\n');
        }
        if (!nodeIncidents.isEmpty()) {
            sb.append("• Derniers événements :\n");
            for (IncidentRecord inc : nodeIncidents) {
                sb.append("  - ").append(TimeFormatter.formatTimestamp(inc.timestampMs()))
                        .append(" ").append(inc.eventType()).append(" : ").append(inc.message()).append('\n');
            }
        }
        return sb.toString();
    }

    private String buildGeneralDiagnostic(ClusterContext ctx) {
        long active = ctx.nodes().stream().filter(n -> n.getState() == NodeState.ACTIVE).count();
        long failed = ctx.nodes().stream().filter(n -> n.getState() == NodeState.FAILED).count();
        long reassigned = ctx.tasks().stream().filter(t -> t.retryCount() > 0).count();

        StringBuilder sb = new StringBuilder();
        sb.append("Synthèse opérationnelle du cluster :\n");
        sb.append("• Nœuds actifs : ").append(active).append("/").append(ctx.nodes().size())
                .append(" | En panne : ").append(failed)
                .append(" | Tâches réaffectées : ").append(reassigned).append('\n');
        sb.append("• Pistes concrètes pour améliorer la résilience :\n");
        if (failed > 0) {
            sb.append("  1. Restaurer les nœuds FAILED via les recommandations soumises à validation humaine.\n");
        } else {
            sb.append("  1. Activer la signature HMAC-SHA256 sur UDP et TLS sur RMI/ActiveMQ dans la vue Security.\n");
        }
        sb.append("  2. Ajuster les seuils SUSPECT/FAILED en cas de latence réseau élevée afin d'éviter les faux positifs.\n");
        sb.append("  3. Vérifier la distribution des tâches actives et les prédictions Isolation Forest sur les nœuds instables.");
        return sb.toString();
    }
}
