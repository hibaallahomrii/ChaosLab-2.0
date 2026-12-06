package chaoslab.ai;

import chaoslab.coordinator.FailureDetectorService;
import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.ml.RiskLevel;
import chaoslab.model.ChaosEvent;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.persistence.SqlitePersistenceManager;
import chaoslab.simulation.SimulationManager;
import chaoslab.task.TaskManagementService;
import chaoslab.util.ChaosLogger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Service SOA générant des recommandations explicables avec validation humaine obligatoire.
 * Aucune action critique n'est exécutée sans approbation explicite de l'utilisateur.
 */
public final class AIRecommendationService {

    private final FailureDetectorService failureDetector;
    private final SimulationManager simulationManager;
    private final TaskManagementService taskService;
    private final SqlitePersistenceManager persistence;
    private final Consumer<ChaosEvent> eventSink;

    private final Map<String, AIRecommendation> recommendations = new ConcurrentHashMap<>();
    private final AtomicLong idSeq = new AtomicLong(0L);

    public AIRecommendationService(
            FailureDetectorService failureDetector,
            SimulationManager simulationManager,
            TaskManagementService taskService,
            SqlitePersistenceManager persistence,
            Consumer<ChaosEvent> eventSink) {
        this.failureDetector = failureDetector;
        this.simulationManager = simulationManager;
        this.taskService = taskService;
        this.persistence = persistence;
        this.eventSink = eventSink;
    }

    public synchronized List<AIRecommendation> evaluateAndRefresh(ClusterContext context) {
        if (context == null) {
            return getRecommendations();
        }
        long now = System.currentTimeMillis();

        for (NodeInfo node : context.nodes()) {
            String nodeId = node.getNodeId();
            if (node.getState() == NodeState.FAILED) {
                if (node.isNetworkPartitioned() && node.isProcessRunning()) {
                    addIfNoPending(new AIRecommendation(
                            nextId(),
                            AIRecommendation.ActionType.RESTORE_NODE,
                            nodeId,
                            nodeId + " est marqué FAILED alors que son processus (PID=" + node.getPid() + ") tourne toujours : probable coupure/partition réseau.",
                            "HIGH",
                            "LOW (rétablit uniquement le flux UDP)",
                            AIRecommendation.Status.PENDING,
                            now,
                            "state=FAILED, processRunning=true, networkPartitioned=true"
                    ));
                } else {
                    addIfNoPending(new AIRecommendation(
                            nextId(),
                            AIRecommendation.ActionType.RESTART_NODE,
                            nodeId,
                            nodeId + " est FAILED sans processus actif (" + node.getFailureCount() + " panne(s) détectée(s)).",
                            "CRITICAL",
                            "MEDIUM (relance un processus JVM indépendant)",
                            AIRecommendation.Status.PENDING,
                            now,
                            "state=FAILED, processRunning=false, failures=" + node.getFailureCount()
                    ));
                }
                if (node.getActiveTaskCount() > 0) {
                    addIfNoPending(new AIRecommendation(
                            nextId(),
                            AIRecommendation.ActionType.REASSIGN_TASKS,
                            nodeId,
                            node.getActiveTaskCount() + " tâche(s) encore rattachée(s) à " + nodeId + ".",
                            "HIGH",
                            "LOW (déplace les tâches vers un nœud ACTIVE)",
                            AIRecommendation.Status.PENDING,
                            now,
                            "activeTasks=" + node.getActiveTaskCount()
                    ));
                }
            } else if (node.getState() == NodeState.SUSPECT && node.getLatencyMs() > 250.0) {
                addIfNoPending(new AIRecommendation(
                        nextId(),
                        AIRecommendation.ActionType.INCREASE_TIMEOUT,
                        nodeId,
                        nodeId + " est SUSPECT avec une latence de " + String.format(Locale.ROOT, "%.0f ms", node.getLatencyMs()) + ". Augmenter temporairement le timeout évite les faux positifs.",
                        "MEDIUM",
                        "LOW (ajuste SUSPECT/FAILED de +1000 ms)",
                        AIRecommendation.Status.PENDING,
                        now,
                        "state=SUSPECT, latencyMs=" + node.getLatencyMs()
                ));
            }
        }

        for (NodeRiskAssessment risk : context.risks()) {
            if ((risk.riskLevel() == RiskLevel.HIGH || risk.riskLevel() == RiskLevel.CRITICAL)) {
                AnomalyDetectionResult anomaly = context.anomalies().stream()
                        .filter(a -> a.nodeId().equals(risk.nodeId()))
                        .findFirst()
                        .orElse(null);
                if (anomaly != null && "ANOMALY".equals(anomaly.verdict())) {
                    addIfNoPending(new AIRecommendation(
                            nextId(),
                            AIRecommendation.ActionType.RUN_DIAGNOSTIC,
                            risk.nodeId(),
                            "Anomalie Isolation Forest sur " + risk.nodeId() + " (" + String.join(", ", anomaly.contributingMetrics()) + ").",
                            risk.riskLevel() == RiskLevel.CRITICAL ? "HIGH" : "MEDIUM",
                            "LOW (inspection non destructive)",
                            AIRecommendation.Status.PENDING,
                            now,
                            String.format(Locale.ROOT, "anomalyScore=%.3f, risk=%s", anomaly.anomalyScore(), risk.riskLevel())
                    ));
                }
            }
        }

        return getRecommendations();
    }

    public synchronized AIRecommendation acceptRecommendation(String recommendationId) {
        AIRecommendation rec = recommendations.get(recommendationId);
        if (rec == null) {
            throw new IllegalArgumentException("Recommandation introuvable : " + recommendationId);
        }
        if (rec.status() != AIRecommendation.Status.PENDING) {
            return rec;
        }
        AIRecommendation accepted = rec.withStatus(AIRecommendation.Status.ACCEPTED);
        recommendations.put(recommendationId, accepted);
        persist(accepted);

        try {
            executeApprovedAction(accepted);
            AIRecommendation executed = accepted.withStatus(AIRecommendation.Status.EXECUTED);
            recommendations.put(recommendationId, executed);
            persist(executed);
            emit(new ChaosEvent(System.currentTimeMillis(), rec.targetNodeId(), NodeEventType.AI_RECOMMENDATION,
                    "Recommandation approuvée et exécutée : " + rec.actionType() + " sur " + rec.targetNodeId(),
                    -1L, "AI_ASSISTANT"));
            return executed;
        } catch (Exception e) {
            AIRecommendation failed = accepted.withStatus(AIRecommendation.Status.FAILED);
            recommendations.put(recommendationId, failed);
            persist(failed);
            ChaosLogger.warn("AI-Recommendations", "Échec exécution recommandation " + recommendationId + " : " + e.getMessage());
            return failed;
        }
    }

    public synchronized AIRecommendation rejectRecommendation(String recommendationId) {
        AIRecommendation rec = recommendations.get(recommendationId);
        if (rec == null) {
            throw new IllegalArgumentException("Recommandation introuvable : " + recommendationId);
        }
        AIRecommendation rejected = rec.withStatus(AIRecommendation.Status.REJECTED);
        recommendations.put(recommendationId, rejected);
        persist(rejected);
        return rejected;
    }

    private void executeApprovedAction(AIRecommendation rec) throws IOException {
        switch (rec.actionType()) {
            case RESTART_NODE, RESTORE_NODE -> simulationManager.restoreNode(rec.targetNodeId());
            case REASSIGN_TASKS -> taskService.onNodeFailed(rec.targetNodeId());
            case INCREASE_TIMEOUT -> {
                FailureDetectorConfig current = failureDetector.getConfig();
                failureDetector.updateConfig(new FailureDetectorConfig(
                        current.getHeartbeatIntervalMs(),
                        current.getSuspectThresholdMs() + 1000L,
                        current.getFailedThresholdMs() + 1500L
                ));
            }
            case ISOLATE_NODE -> simulationManager.executeScenario(
                    chaoslab.simulation.SimulationScenario.SIMULATED_NETWORK_LOSS, rec.targetNodeId());
            case RUN_DIAGNOSTIC -> simulationManager.probeAndSyncNode(rec.targetNodeId());
        }
    }

    public List<AIRecommendation> getRecommendations() {
        List<AIRecommendation> list = new ArrayList<>(recommendations.values());
        list.sort(Comparator.comparingLong(AIRecommendation::createdAtMs).reversed());
        return list;
    }

    private void addIfNoPending(AIRecommendation candidate) {
        boolean duplicatePending = recommendations.values().stream()
                .anyMatch(r -> r.status() == AIRecommendation.Status.PENDING
                        && r.actionType() == candidate.actionType()
                        && r.targetNodeId().equals(candidate.targetNodeId()));
        if (duplicatePending) {
            return;
        }
        recommendations.put(candidate.id(), candidate);
        persist(candidate);
        emit(new ChaosEvent(candidate.createdAtMs(), candidate.targetNodeId(), NodeEventType.AI_RECOMMENDATION,
                "Nouvelle recommandation IA (" + candidate.priority() + ") : " + candidate.actionType()
                        + " sur " + candidate.targetNodeId(), -1L, "AI_ASSISTANT"));
    }

    private void persist(AIRecommendation rec) {
        if (persistence != null && persistence.isAvailable()) {
            persistence.upsertAiRecommendation(
                    rec.id(), rec.createdAtMs(), rec.actionType().name(), rec.targetNodeId(),
                    rec.justification(), rec.priority(), rec.actionRisk(), rec.status().name(), rec.evidenceSummary()
            );
        }
    }

    private void emit(ChaosEvent event) {
        if (eventSink != null) {
            eventSink.accept(event);
        }
    }

    private String nextId() {
        return "REC-" + (100L + idSeq.incrementAndGet());
    }
}
