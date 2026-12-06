package chaoslab.ml;

import chaoslab.model.ChaosEvent;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.monitoring.NodeMetricSample;
import chaoslab.persistence.SqlitePersistenceManager;
import chaoslab.util.ChaosConfig;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.Consumer;

/**
 * Moteur d'évaluation du risque de panne et d'orchestration Isolation Forest.
 *
 * <p>Sépare explicitement l'évaluation déterministe (basée sur état, pertes, latence et historique)
 * du score Isolation Forest, et signale clairement lorsque le modèle est en phase d'apprentissage.
 */
public final class RiskAssessmentEngine {

    private static final int MAX_PREDICTION_HISTORY = 120;

    private final IsolationForestDetector detector;
    private final SqlitePersistenceManager persistence;
    private final Consumer<ChaosEvent> eventSink;
    private final Map<String, AnomalyDetectionResult> latestAnomalies = new ConcurrentHashMap<>();
    private final Map<String, NodeRiskAssessment> latestRisks = new ConcurrentHashMap<>();
    private final Deque<AnomalyDetectionResult> predictionHistory = new ConcurrentLinkedDeque<>();
    private final Map<String, Long> lastAnomalyEventMsByNode = new ConcurrentHashMap<>();

    public RiskAssessmentEngine(
            Path modelsDir,
            SqlitePersistenceManager persistence,
            Consumer<ChaosEvent> eventSink) {
        this.detector = new IsolationForestDetector(modelsDir);
        this.persistence = persistence;
        this.eventSink = eventSink;
        loadLatestModelIfPresent(modelsDir);
        initDefaults();
    }

    private void loadLatestModelIfPresent(Path modelsDir) {
        if (modelsDir == null) {
            return;
        }
        try {
            detector.loadModel(modelsDir.resolve("latest-isolation-forest.bin"));
        } catch (Exception ignored) {
        }
    }

    private void initDefaults() {
        long now = System.currentTimeMillis();
        for (String nodeId : ChaosConfig.NODE_IDS) {
            latestAnomalies.put(nodeId, new AnomalyDetectionResult(
                    nodeId, now, -1.0, "LEARNING",
                    List.of("En attente d'observations réelles"), "untrained",
                    "Modèle en phase d'apprentissage"
            ));
            latestRisks.put(nodeId, new NodeRiskAssessment(
                    nodeId, RiskLevel.LOW, 0.0, -1.0, "LEARNING",
                    List.of("Aucune anomalie observée"), now
            ));
        }
    }

    public void evaluateSample(NodeMetricSample sample, long expectedIntervalMs) {
        if (sample == null || sample.nodeId() == null) {
            return;
        }
        FeatureVector fv = new FeatureVector(
                sample.nodeId(),
                sample.timestampMs(),
                sample.heartbeatIntervalMs(),
                sample.latencyMs(),
                sample.missingHeartbeatCount(),
                sample.reconnectionCount(),
                sample.packetLossRatePercent(),
                sample.cpuUsagePercent(),
                sample.memoryUsagePercent(),
                sample.uptimeMs(),
                sample.state(),
                sample.failureCount()
        );

        detector.recordObservation(fv, expectedIntervalMs);
        AnomalyDetectionResult anomalyResult = detector.score(fv, expectedIntervalMs);
        latestAnomalies.put(sample.nodeId(), anomalyResult);

        NodeRiskAssessment risk = computeRisk(fv, anomalyResult, expectedIntervalMs);
        latestRisks.put(sample.nodeId(), risk);

        if ("ANOMALY".equals(anomalyResult.verdict())) {
            predictionHistory.addFirst(anomalyResult);
            while (predictionHistory.size() > MAX_PREDICTION_HISTORY) {
                predictionHistory.pollLast();
            }
            if (persistence != null && persistence.isAvailable()) {
                persistence.saveMlPrediction(
                        sample.nodeId(),
                        anomalyResult.timestampMs(),
                        anomalyResult.anomalyScore(),
                        anomalyResult.verdict(),
                        risk.riskLevel().name(),
                        risk.riskScore(),
                        anomalyResult.modelVersion(),
                        String.join("; ", anomalyResult.contributingMetrics())
                );
            }
            long prevEvent = lastAnomalyEventMsByNode.getOrDefault(sample.nodeId(), 0L);
            if (sample.timestampMs() - prevEvent >= 8000L && eventSink != null) {
                lastAnomalyEventMsByNode.put(sample.nodeId(), sample.timestampMs());
                eventSink.accept(new ChaosEvent(
                        sample.timestampMs(),
                        sample.nodeId(),
                        NodeEventType.ANOMALY_DETECTED,
                        String.format("Anomalie ML détectée sur %s (score=%.3f, risque=%s) : %s",
                                sample.nodeId(), anomalyResult.anomalyScore(), risk.riskLevel().name(),
                                String.join(", ", anomalyResult.contributingMetrics())),
                        -1L,
                        "ML_IFOREST"
                ));
            }
        }
    }

    private NodeRiskAssessment computeRisk(FeatureVector fv, AnomalyDetectionResult anomaly, long expectedIntervalMs) {
        List<String> factors = new ArrayList<>();
        double score = 0.0;

        if (NodeState.FAILED.name().equals(fv.previousState())) {
            score += 55.0;
            factors.add("État courant FAILED (+55)");
        } else if (NodeState.SUSPECT.name().equals(fv.previousState())) {
            score += 35.0;
            factors.add("État courant SUSPECT (+35)");
        } else if (NodeState.RECOVERING.name().equals(fv.previousState())) {
            score += 20.0;
            factors.add("Reprise en cours (+20)");
        }

        if (fv.failureHistoryCount() > 0) {
            double fPts = Math.min(25.0, fv.failureHistoryCount() * 8.0);
            score += fPts;
            factors.add(String.format("Historique pannes=%d (+%.0f)", fv.failureHistoryCount(), fPts));
        }

        if (fv.packetLossRatePercent() > 0.5) {
            double lossPts = Math.min(25.0, fv.packetLossRatePercent() * 0.8);
            score += lossPts;
            factors.add(String.format("Taux perte UDP=%.1f%% (+%.0f)", fv.packetLossRatePercent(), lossPts));
        }

        if (fv.networkLatencyMs() > 120.0) {
            double latPts = Math.min(20.0, (fv.networkLatencyMs() - 100.0) / 30.0);
            score += latPts;
            factors.add(String.format("Latence=%.0f ms (+%.0f)", fv.networkLatencyMs(), latPts));
        }

        String confidence;
        if (anomaly.anomalyScore() >= 0.0) {
            if ("ANOMALY".equals(anomaly.verdict())) {
                double mlPts = Math.min(30.0, (anomaly.anomalyScore() - 0.50) * 80.0);
                score += mlPts;
                factors.add(String.format("Score Isolation Forest=%.3f [ANOMALY] (+%.0f)",
                        anomaly.anomalyScore(), mlPts));
            } else {
                factors.add(String.format("Score Isolation Forest=%.3f [NORMAL]", anomaly.anomalyScore()));
            }
            confidence = detector.getStatus().trainingSource().equals("REAL_CLUSTER_OBSERVATIONS")
                    ? "TRAINED"
                    : "LIMITED (amorcé sur jeu synthétique)";
        } else {
            confidence = "LEARNING (confiance limitée)";
            factors.add(anomaly.confidenceNote());
        }

        double clamped = Math.min(100.0, Math.max(0.0, score));
        RiskLevel level;
        if (clamped >= 75.0) {
            level = RiskLevel.CRITICAL;
        } else if (clamped >= 50.0) {
            level = RiskLevel.HIGH;
        } else if (clamped >= 25.0) {
            level = RiskLevel.MEDIUM;
        } else {
            level = RiskLevel.LOW;
        }
        if (factors.isEmpty()) {
            factors.add("Comportement nominal observé");
        }
        return new NodeRiskAssessment(
                fv.nodeId(),
                level,
                clamped,
                anomaly.anomalyScore(),
                confidence,
                factors,
                fv.timestampMs()
        );
    }

    public List<NodeInfo> enrichNodeInfos(List<NodeInfo> baseNodes, Map<String, Integer> activeTaskCounts) {
        List<NodeInfo> enriched = new ArrayList<>(baseNodes.size());
        for (NodeInfo info : baseNodes) {
            AnomalyDetectionResult anomaly = latestAnomalies.get(info.getNodeId());
            NodeRiskAssessment risk = latestRisks.get(info.getNodeId());
            double score = anomaly != null ? anomaly.anomalyScore() : -1.0;
            String riskLabel = risk != null ? risk.riskLevel().name() : "LOW";
            int tasks = activeTaskCounts != null ? activeTaskCounts.getOrDefault(info.getNodeId(), 0) : 0;
            enriched.add(info.withEnrichment(score, riskLabel, tasks));
        }
        return enriched;
    }

    public List<AnomalyDetectionResult> getLatestAnomalies() {
        List<AnomalyDetectionResult> list = new ArrayList<>();
        for (String nodeId : ChaosConfig.NODE_IDS) {
            AnomalyDetectionResult r = latestAnomalies.get(nodeId);
            if (r != null) {
                list.add(r);
            }
        }
        return list;
    }

    public List<NodeRiskAssessment> getLatestRisks() {
        List<NodeRiskAssessment> list = new ArrayList<>();
        for (String nodeId : ChaosConfig.NODE_IDS) {
            NodeRiskAssessment r = latestRisks.get(nodeId);
            if (r != null) {
                list.add(r);
            }
        }
        return list;
    }

    public NodeRiskAssessment getRiskForNode(String nodeId) {
        return latestRisks.get(nodeId);
    }

    public List<AnomalyDetectionResult> getPredictionHistory(int limit) {
        List<AnomalyDetectionResult> all = new ArrayList<>(predictionHistory);
        if (limit <= 0 || all.size() <= limit) {
            return all;
        }
        return new ArrayList<>(all.subList(0, limit));
    }

    public IsolationForestDetector getDetector() {
        return detector;
    }
}
