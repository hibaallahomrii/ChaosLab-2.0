package chaoslab.monitoring;

import chaoslab.model.ChaosEvent;
import chaoslab.persistence.IncidentRecord;
import chaoslab.persistence.SqlitePersistenceManager;
import chaoslab.util.ChaosConfig;

import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Service centralisé de collecte bornée en mémoire et d'historisation SQLite
 * des métriques de supervision et des incidents du cluster.
 */
public final class MonitoringHistoryService {

    private static final int MAX_SAMPLES_PER_NODE = 120;
    private static final int MAX_INCIDENTS_IN_MEMORY = 250;

    private final Map<String, Deque<NodeMetricSample>> samplesByNode = new ConcurrentHashMap<>();
    private final Deque<IncidentRecord> recentIncidents = new ConcurrentLinkedDeque<>();
    private final SqlitePersistenceManager persistence;

    public MonitoringHistoryService(SqlitePersistenceManager persistence) {
        this.persistence = persistence;
        for (String nodeId : ChaosConfig.NODE_IDS) {
            samplesByNode.put(nodeId, new ConcurrentLinkedDeque<>());
        }
        reloadFromPersistence();
    }

    private void reloadFromPersistence() {
        if (persistence == null || !persistence.isAvailable()) {
            return;
        }
        List<IncidentRecord> persistedIncidents = persistence.loadRecentIncidents(MAX_INCIDENTS_IN_MEMORY);
        for (int i = persistedIncidents.size() - 1; i >= 0; i--) {
            recentIncidents.addFirst(persistedIncidents.get(i));
        }
        for (String nodeId : ChaosConfig.NODE_IDS) {
            List<NodeMetricSample> persistedSamples = persistence.loadRecentMetrics(nodeId, MAX_SAMPLES_PER_NODE);
            Deque<NodeMetricSample> deque = samplesByNode.get(nodeId);
            for (int i = persistedSamples.size() - 1; i >= 0; i--) {
                deque.addLast(persistedSamples.get(i));
            }
        }
    }

    public void recordSample(NodeMetricSample sample) {
        if (sample == null || sample.nodeId() == null) {
            return;
        }
        Deque<NodeMetricSample> deque = samplesByNode.computeIfAbsent(sample.nodeId(), k -> new ConcurrentLinkedDeque<>());
        deque.addLast(sample);
        while (deque.size() > MAX_SAMPLES_PER_NODE) {
            deque.pollFirst();
        }
        if (persistence != null && persistence.isAvailable()) {
            persistence.saveMetricSample(sample);
        }
    }

    public void recordIncident(ChaosEvent event, long recoveryDurationMs) {
        if (event == null) {
            return;
        }
        IncidentRecord rec = new IncidentRecord(
                0L,
                event.getTimestampMs(),
                event.getNodeId() == null ? "CLUSTER" : event.getNodeId(),
                event.getType().name(),
                event.getMessage(),
                event.getDetectionDurationMs(),
                recoveryDurationMs,
                event.getSourceChannel()
        );
        recentIncidents.addFirst(rec);
        while (recentIncidents.size() > MAX_INCIDENTS_IN_MEMORY) {
            recentIncidents.pollLast();
        }
        if (persistence != null && persistence.isAvailable()) {
            persistence.saveIncident(
                    rec.timestampMs(),
                    rec.nodeId(),
                    rec.eventType(),
                    rec.message(),
                    rec.detectionDurationMs(),
                    rec.recoveryDurationMs(),
                    rec.sourceChannel()
            );
        }
    }

    public List<NodeMetricSample> getSamplesForNode(String nodeId, int limit) {
        Deque<NodeMetricSample> deque = samplesByNode.get(nodeId);
        if (deque == null) {
            return List.of();
        }
        List<NodeMetricSample> all = new ArrayList<>(deque);
        if (limit <= 0 || all.size() <= limit) {
            return all;
        }
        return new ArrayList<>(all.subList(all.size() - limit, all.size()));
    }

    public List<NodeMetricSample> getAllRecentSamples(int limitPerNode) {
        List<NodeMetricSample> result = new ArrayList<>();
        for (String nodeId : ChaosConfig.NODE_IDS) {
            result.addAll(getSamplesForNode(nodeId, limitPerNode));
        }
        return result;
    }

    public List<IncidentRecord> getRecentIncidents(int limit) {
        List<IncidentRecord> all = new ArrayList<>(recentIncidents);
        if (limit <= 0 || all.size() <= limit) {
            return all;
        }
        return new ArrayList<>(all.subList(0, limit));
    }

    public double computeAverageRecoveryTimeMs() {
        long sum = 0L;
        int count = 0;
        for (IncidentRecord rec : recentIncidents) {
            if ("NODE_RECOVERED".equals(rec.eventType()) && rec.recoveryDurationMs() >= 0L) {
                sum += rec.recoveryDurationMs();
                count++;
            }
        }
        return count > 0 ? ((double) sum / count) : -1.0;
    }

    public double computeAverageDetectionTimeMs() {
        long sum = 0L;
        int count = 0;
        for (IncidentRecord rec : recentIncidents) {
            if ("NODE_FAILED".equals(rec.eventType()) && rec.detectionDurationMs() >= 0L) {
                sum += rec.detectionDurationMs();
                count++;
            }
        }
        return count > 0 ? ((double) sum / count) : -1.0;
    }
}
