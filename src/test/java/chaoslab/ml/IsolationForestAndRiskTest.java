package chaoslab.ml;

import chaoslab.monitoring.NodeMetricSample;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IsolationForestAndRiskTest {

    @TempDir
    Path tempDir;

    @Test
    void learnsFromRealSamplesTrainsSmileModelAndDetectsAnomaly() throws Exception {
        IsolationForestDetector detector = new IsolationForestDetector(tempDir);
        long now = System.currentTimeMillis();

        // Phase LEARNING avant 15 échantillons
        for (int i = 0; i < 10; i++) {
            FeatureVector v = new FeatureVector(
                    "Node-1", now + i * 1000L, 1000L + (i % 3) * 8L, 8.0 + (i % 4) * 2.0,
                    0L, 0, 0.0, 10.0 + i * 0.4, 30.0 + i * 0.3, 10_000L + i * 1000L, "ACTIVE", 0
            );
            detector.recordObservation(v, 1000L);
        }
        assertFalse(detector.getStatus().trained());
        assertEquals("LEARNING", detector.score(new FeatureVector(
                "Node-1", now, 1000L, 10.0, 0L, 0, 0.0, 12.0, 31.0, 20_000L, "ACTIVE", 0), 1000L).verdict());

        // Compléter jusqu'à >= 15 échantillons variés pour déclencher IsolationForest.fit()
        for (int i = 10; i < 25; i++) {
            FeatureVector v = new FeatureVector(
                    "Node-1", now + i * 1000L, 990L + (i % 5) * 12L, 6.0 + (i % 6) * 3.0,
                    0L, 0, 0.0, 11.0 + (i % 5) * 2.0, 32.0 + (i % 4), 25_000L + i * 1000L, "ACTIVE", 0
            );
            detector.recordObservation(v, 1000L);
        }
        assertTrue(detector.getStatus().trained());
        assertEquals("REAL_CLUSTER_OBSERVATIONS", detector.getStatus().trainingSource());
        assertTrue(Files.exists(tempDir.resolve("latest-isolation-forest.bin")));

        FeatureVector normalPoint = new FeatureVector(
                "Node-1", now + 30_000L, 1005L, 11.0, 0L, 0, 0.0, 13.0, 33.0, 50_000L, "ACTIVE", 0
        );
        FeatureVector outlierPoint = new FeatureVector(
                "Node-1", now + 31_000L, 4800L, 2200.0, 18L, 4, 65.0, 96.0, 94.0, 500L, "SUSPECT", 3
        );
        AnomalyDetectionResult normalRes = detector.score(normalPoint, 1000L);
        AnomalyDetectionResult outlierRes = detector.score(outlierPoint, 1000L);

        assertTrue(normalRes.anomalyScore() >= 0.0);
        assertTrue(outlierRes.anomalyScore() > normalRes.anomalyScore(),
                "Le vecteur dégradé doit obtenir un score Isolation Forest supérieur au régime nominal");

        // Vérifier rechargement du modèle sérialisé
        IsolationForestDetector reloaded = new IsolationForestDetector(tempDir);
        assertTrue(reloaded.loadModel(tempDir.resolve("latest-isolation-forest.bin")));
        assertTrue(reloaded.getStatus().trained());
    }

    @Test
    void syntheticBenchmarkAndRiskAssessmentWorkTransparently() {
        RiskAssessmentEngine engine = new RiskAssessmentEngine(tempDir, null, null);
        IsolationForestDetector.ModelEvaluationReport report = engine.getDetector().evaluateOnSyntheticBenchmark();
        assertTrue(report.totalSamples() > 0);
        assertTrue(report.disclaimer().toLowerCase().contains("synth"));

        long now = System.currentTimeMillis();
        NodeMetricSample degraded = new NodeMetricSample(
                "Node-3", now, 2800L, 850.0, 12L, 3, 40.0, 88.0, 82.0, 0L, "FAILED", 2, -1.0, "LOW"
        );
        engine.evaluateSample(degraded, 1000L);

        NodeRiskAssessment risk = engine.getRiskForNode("Node-3");
        assertTrue(risk.riskLevel() == RiskLevel.HIGH || risk.riskLevel() == RiskLevel.CRITICAL);
        assertTrue(risk.riskScore() >= 70.0);
        assertFalse(risk.factors().isEmpty());
    }
}
