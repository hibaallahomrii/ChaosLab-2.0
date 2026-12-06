package chaoslab.monitoring;

import chaoslab.model.ChaosEvent;
import chaoslab.model.NodeEventType;
import chaoslab.persistence.IncidentRecord;
import chaoslab.persistence.SqlitePersistenceManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalyticsAndPersistenceTest {

    @TempDir
    Path tempDir;

    @Test
    void sqlitePersistsAndReloadsMetricsIncidentsTasksMlAndChaos() {
        Path dbFile = tempDir.resolve("chaoslab-test.db");

        try (SqlitePersistenceManager pm = new SqlitePersistenceManager(dbFile.toString())) {
            pm.init();
            assertTrue(pm.isAvailable());

            long now = System.currentTimeMillis();
            pm.saveIncident(now, "Node-2", "NODE_FAILED", "Node-2 timeout", 2400L, -1L, "COORDINATOR");
            pm.saveIncident(now + 3000L, "Node-2", "NODE_RECOVERED", "Node-2 recovered", 2400L, 3000L, "COORDINATOR");

            pm.saveMetricSample(new NodeMetricSample(
                    "Node-2", now, 1000L, 12.5, 0L, 0, 0.0, 14.2, 32.5, 5000L, "ACTIVE", 0, 0.42, "LOW"
            ));
            pm.saveMlPrediction("Node-2", now, 0.67, "ANOMALY", "HIGH", 62.0, "iforest-real-v1", "Latence");
            pm.upsertAiRecommendation("REC-101", now, "RESTART_NODE", "Node-2", "Dead process", "CRITICAL", "MEDIUM", "PENDING", "pid=-1");
            pm.upsertTask("TASK-1001", "TASK-1001-ATT-1", "TestCompute", "NUMERIC_COMPUTE", "Node-1",
                    "COMPLETED", 100, now, now + 50L, now + 1200L, 0, 3, "OK", "ATT-1@Node-1:COMPLETED");
            pm.upsertChaosExperiment("EXP-101", "NETWORK_DELAY", "Node-3", "COMPLETED", now, now + 2000L, 2000L, "Delay test");
        }

        // Réouverture de la même base pour vérifier la persistance réelle sur disque
        try (SqlitePersistenceManager reopened = new SqlitePersistenceManager(dbFile.toString())) {
            reopened.init();
            assertTrue(reopened.isAvailable());

            MonitoringHistoryService history = new MonitoringHistoryService(reopened);
            List<IncidentRecord> incidents = history.getRecentIncidents(10);
            assertEquals(2, incidents.size());
            assertEquals(2400.0, history.computeAverageDetectionTimeMs(), 0.01);
            assertEquals(3000.0, history.computeAverageRecoveryTimeMs(), 0.01);

            List<NodeMetricSample> samples = history.getSamplesForNode("Node-2", 10);
            assertEquals(1, samples.size());
            assertEquals(12.5, samples.get(0).latencyMs(), 0.01);

            assertEquals(1, reopened.loadRecentMlPredictions(10).size());
            assertEquals(1, reopened.loadRecentTasks(10).size());
            assertEquals(1, reopened.loadRecentChaosExperiments(10).size());
        }
    }

    @Test
    void monitoringHistoryComputesRealMttdAndMttr() {
        MonitoringHistoryService history = new MonitoringHistoryService(null);
        long t0 = System.currentTimeMillis();
        history.recordIncident(new ChaosEvent(t0, "Node-1", NodeEventType.NODE_FAILED, "fail 1", 1200L, "COORDINATOR"), -1L);
        history.recordIncident(new ChaosEvent(t0 + 2000L, "Node-1", NodeEventType.NODE_RECOVERED, "rec 1", 1200L, "COORDINATOR"), 2000L);
        history.recordIncident(new ChaosEvent(t0 + 4000L, "Node-3", NodeEventType.NODE_FAILED, "fail 2", 1800L, "COORDINATOR"), -1L);
        history.recordIncident(new ChaosEvent(t0 + 8000L, "Node-3", NodeEventType.NODE_RECOVERED, "rec 2", 1800L, "COORDINATOR"), 4000L);

        assertEquals(1500.0, history.computeAverageDetectionTimeMs(), 0.01);
        assertEquals(3000.0, history.computeAverageRecoveryTimeMs(), 0.01);
    }

    @Test
    void limitedHistorySlicesAreSerializableForRmi() throws Exception {
        MonitoringHistoryService history = new MonitoringHistoryService(null);
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < 60; i++) {
            history.recordIncident(new ChaosEvent(t0 + i, "Node-1", NodeEventType.NODE_SUSPECT,
                    "incident " + i, 500L, "COORDINATOR"), -1L);
            history.recordSample(new NodeMetricSample("Node-1", t0 + i, 1000L, 10.0, 0L, 0,
                    0.0, 15.0, 35.0, 1000L, "ACTIVE", 0, -1.0, "LOW"));
        }

        List<IncidentRecord> incidents = history.getRecentIncidents(40);
        List<NodeMetricSample> samples = history.getSamplesForNode("Node-1", 20);
        assertEquals(40, incidents.size());
        assertEquals(20, samples.size());

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(incidents);
            oos.writeObject(samples);
            assertTrue(baos.size() > 0);
        }
    }
}
