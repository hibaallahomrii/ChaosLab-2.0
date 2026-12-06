package chaoslab.persistence;

import chaoslab.monitoring.NodeMetricSample;
import chaoslab.util.ChaosLogger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Gestionnaire de persistance SQLite mono-fichier pour ChaosLab 2.0 :
 * incidents, métriques, prédictions ML, recommandations IA, tâches distribuées et expériences Chaos.
 */
public final class SqlitePersistenceManager implements AutoCloseable {

    private final String dbPath;
    private Connection connection;
    private volatile boolean available;

    public SqlitePersistenceManager(String dbPath) {
        this.dbPath = (dbPath == null || dbPath.isBlank()) ? "data/chaoslab.db" : dbPath.trim();
    }

    public synchronized void init() {
        if (connection != null) {
            return;
        }
        try {
            if (!":memory:".equals(dbPath)) {
                Path parent = Path.of(dbPath).toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
            }
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
            try (Statement st = connection.createStatement()) {
                if (!":memory:".equals(dbPath)) {
                    st.execute("PRAGMA journal_mode=WAL;");
                }
                st.execute("""
                        CREATE TABLE IF NOT EXISTS incidents (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            timestamp_ms INTEGER NOT NULL,
                            node_id TEXT NOT NULL,
                            event_type TEXT NOT NULL,
                            message TEXT NOT NULL,
                            detection_duration_ms INTEGER NOT NULL,
                            recovery_duration_ms INTEGER NOT NULL,
                            source_channel TEXT NOT NULL
                        );
                        """);
                st.execute("""
                        CREATE TABLE IF NOT EXISTS metrics (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            node_id TEXT NOT NULL,
                            timestamp_ms INTEGER NOT NULL,
                            heartbeat_interval_ms INTEGER NOT NULL,
                            latency_ms REAL NOT NULL,
                            missing_hb_count INTEGER NOT NULL,
                            reconnection_count INTEGER NOT NULL,
                            packet_loss_rate REAL NOT NULL,
                            cpu_usage_pct REAL NOT NULL,
                            memory_usage_pct REAL NOT NULL,
                            uptime_ms INTEGER NOT NULL,
                            state TEXT NOT NULL,
                            failure_count INTEGER NOT NULL,
                            anomaly_score REAL NOT NULL,
                            risk_level TEXT NOT NULL
                        );
                        """);
                st.execute("""
                        CREATE TABLE IF NOT EXISTS ml_predictions (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            node_id TEXT NOT NULL,
                            timestamp_ms INTEGER NOT NULL,
                            anomaly_score REAL NOT NULL,
                            verdict TEXT NOT NULL,
                            risk_level TEXT NOT NULL,
                            risk_score REAL NOT NULL,
                            model_version TEXT NOT NULL,
                            contributing_metrics TEXT NOT NULL
                        );
                        """);
                st.execute("""
                        CREATE TABLE IF NOT EXISTS ai_recommendations (
                            id TEXT PRIMARY KEY,
                            created_at_ms INTEGER NOT NULL,
                            action_type TEXT NOT NULL,
                            target_node_id TEXT NOT NULL,
                            justification TEXT NOT NULL,
                            priority TEXT NOT NULL,
                            action_risk TEXT NOT NULL,
                            status TEXT NOT NULL,
                            evidence_summary TEXT NOT NULL
                        );
                        """);
                st.execute("""
                        CREATE TABLE IF NOT EXISTS tasks (
                            task_id TEXT PRIMARY KEY,
                            attempt_id TEXT NOT NULL,
                            name TEXT NOT NULL,
                            task_type TEXT NOT NULL,
                            assigned_node_id TEXT,
                            status TEXT NOT NULL,
                            progress_percent INTEGER NOT NULL,
                            created_at_ms INTEGER NOT NULL,
                            started_at_ms INTEGER NOT NULL,
                            completed_at_ms INTEGER NOT NULL,
                            retry_count INTEGER NOT NULL,
                            max_retries INTEGER NOT NULL,
                            result_summary TEXT NOT NULL,
                            history_text TEXT NOT NULL
                        );
                        """);
                st.execute("""
                        CREATE TABLE IF NOT EXISTS chaos_experiments (
                            experiment_id TEXT PRIMARY KEY,
                            experiment_type TEXT NOT NULL,
                            target_node_id TEXT NOT NULL,
                            status TEXT NOT NULL,
                            started_at_ms INTEGER NOT NULL,
                            ended_at_ms INTEGER NOT NULL,
                            duration_ms INTEGER NOT NULL,
                            summary TEXT NOT NULL
                        );
                        """);
            }
            this.available = true;
            ChaosLogger.info("SQLite", "Persistance SQLite initialisée (" + dbPath + ")");
        } catch (Exception e) {
            this.available = false;
            ChaosLogger.warn("SQLite", "Persistance SQLite indisponible (" + e.getMessage() + ")");
        }
    }

    public boolean isAvailable() {
        return available;
    }

    public String getDbPath() {
        return dbPath;
    }

    public synchronized void saveIncident(
            long timestampMs,
            String nodeId,
            String eventType,
            String message,
            long detectionDurationMs,
            long recoveryDurationMs,
            String sourceChannel) {
        if (!available || connection == null) {
            return;
        }
        String sql = """
                INSERT INTO incidents(timestamp_ms, node_id, event_type, message, detection_duration_ms, recovery_duration_ms, source_channel)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, timestampMs);
            ps.setString(2, nonNull(nodeId, "CLUSTER"));
            ps.setString(3, nonNull(eventType, "UNKNOWN"));
            ps.setString(4, nonNull(message, ""));
            ps.setLong(5, detectionDurationMs);
            ps.setLong(6, recoveryDurationMs);
            ps.setString(7, nonNull(sourceChannel, "COORDINATOR"));
            ps.executeUpdate();
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur insertion incident : " + e.getMessage());
        }
    }

    public synchronized List<IncidentRecord> loadRecentIncidents(int limit) {
        List<IncidentRecord> list = new ArrayList<>();
        if (!available || connection == null) {
            return list;
        }
        int safeLimit = Math.max(1, Math.min(limit, 500));
        String sql = """
                SELECT id, timestamp_ms, node_id, event_type, message, detection_duration_ms, recovery_duration_ms, source_channel
                FROM incidents
                ORDER BY id DESC
                LIMIT ?
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new IncidentRecord(
                            rs.getLong("id"),
                            rs.getLong("timestamp_ms"),
                            rs.getString("node_id"),
                            rs.getString("event_type"),
                            rs.getString("message"),
                            rs.getLong("detection_duration_ms"),
                            rs.getLong("recovery_duration_ms"),
                            rs.getString("source_channel")
                    ));
                }
            }
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur lecture incidents : " + e.getMessage());
        }
        return list;
    }

    public synchronized void saveMetricSample(NodeMetricSample sample) {
        if (!available || connection == null || sample == null) {
            return;
        }
        String sql = """
                INSERT INTO metrics(node_id, timestamp_ms, heartbeat_interval_ms, latency_ms, missing_hb_count,
                                    reconnection_count, packet_loss_rate, cpu_usage_pct, memory_usage_pct,
                                    uptime_ms, state, failure_count, anomaly_score, risk_level)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, sample.nodeId());
            ps.setLong(2, sample.timestampMs());
            ps.setLong(3, sample.heartbeatIntervalMs());
            ps.setDouble(4, sample.latencyMs());
            ps.setLong(5, sample.missingHeartbeatCount());
            ps.setInt(6, sample.reconnectionCount());
            ps.setDouble(7, sample.packetLossRatePercent());
            ps.setDouble(8, sample.cpuUsagePercent());
            ps.setDouble(9, sample.memoryUsagePercent());
            ps.setLong(10, sample.uptimeMs());
            ps.setString(11, nonNull(sample.state(), "UNKNOWN"));
            ps.setInt(12, sample.failureCount());
            ps.setDouble(13, sample.anomalyScore());
            ps.setString(14, nonNull(sample.riskLevel(), "LOW"));
            ps.executeUpdate();
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur insertion métrique : " + e.getMessage());
        }
    }

    public synchronized List<NodeMetricSample> loadRecentMetrics(String nodeIdFilter, int limit) {
        List<NodeMetricSample> list = new ArrayList<>();
        if (!available || connection == null) {
            return list;
        }
        int safeLimit = Math.max(1, Math.min(limit, 500));
        boolean filterNode = nodeIdFilter != null && !nodeIdFilter.isBlank();
        String sql = filterNode
                ? "SELECT * FROM metrics WHERE node_id = ? ORDER BY id DESC LIMIT ?"
                : "SELECT * FROM metrics ORDER BY id DESC LIMIT ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            if (filterNode) {
                ps.setString(1, nodeIdFilter);
                ps.setInt(2, safeLimit);
            } else {
                ps.setInt(1, safeLimit);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new NodeMetricSample(
                            rs.getString("node_id"),
                            rs.getLong("timestamp_ms"),
                            rs.getLong("heartbeat_interval_ms"),
                            rs.getDouble("latency_ms"),
                            rs.getLong("missing_hb_count"),
                            rs.getInt("reconnection_count"),
                            rs.getDouble("packet_loss_rate"),
                            rs.getDouble("cpu_usage_pct"),
                            rs.getDouble("memory_usage_pct"),
                            rs.getLong("uptime_ms"),
                            rs.getString("state"),
                            rs.getInt("failure_count"),
                            rs.getDouble("anomaly_score"),
                            rs.getString("risk_level")
                    ));
                }
            }
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur lecture métriques : " + e.getMessage());
        }
        return list;
    }

    public synchronized void saveMlPrediction(
            String nodeId,
            long timestampMs,
            double anomalyScore,
            String verdict,
            String riskLevel,
            double riskScore,
            String modelVersion,
            String contributingMetrics) {
        if (!available || connection == null) {
            return;
        }
        String sql = """
                INSERT INTO ml_predictions(node_id, timestamp_ms, anomaly_score, verdict, risk_level, risk_score, model_version, contributing_metrics)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, nonNull(nodeId, "UNKNOWN"));
            ps.setLong(2, timestampMs);
            ps.setDouble(3, anomalyScore);
            ps.setString(4, nonNull(verdict, "LEARNING"));
            ps.setString(5, nonNull(riskLevel, "LOW"));
            ps.setDouble(6, riskScore);
            ps.setString(7, nonNull(modelVersion, "v1"));
            ps.setString(8, nonNull(contributingMetrics, ""));
            ps.executeUpdate();
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur insertion prédiction ML : " + e.getMessage());
        }
    }

    public synchronized List<PersistedMlPrediction> loadRecentMlPredictions(int limit) {
        List<PersistedMlPrediction> list = new ArrayList<>();
        if (!available || connection == null) {
            return list;
        }
        int safeLimit = Math.max(1, Math.min(limit, 300));
        String sql = "SELECT * FROM ml_predictions ORDER BY id DESC LIMIT ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new PersistedMlPrediction(
                            rs.getString("node_id"),
                            rs.getLong("timestamp_ms"),
                            rs.getDouble("anomaly_score"),
                            rs.getString("verdict"),
                            rs.getString("risk_level"),
                            rs.getDouble("risk_score"),
                            rs.getString("model_version"),
                            rs.getString("contributing_metrics")
                    ));
                }
            }
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur lecture prédictions ML : " + e.getMessage());
        }
        return list;
    }

    public synchronized void upsertAiRecommendation(
            String id,
            long createdAtMs,
            String actionType,
            String targetNodeId,
            String justification,
            String priority,
            String actionRisk,
            String status,
            String evidenceSummary) {
        if (!available || connection == null) {
            return;
        }
        String sql = """
                INSERT INTO ai_recommendations(id, created_at_ms, action_type, target_node_id, justification, priority, action_risk, status, evidence_summary)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET status = excluded.status
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setLong(2, createdAtMs);
            ps.setString(3, actionType);
            ps.setString(4, nonNull(targetNodeId, "CLUSTER"));
            ps.setString(5, nonNull(justification, ""));
            ps.setString(6, nonNull(priority, "MEDIUM"));
            ps.setString(7, nonNull(actionRisk, "LOW"));
            ps.setString(8, nonNull(status, "PENDING"));
            ps.setString(9, nonNull(evidenceSummary, ""));
            ps.executeUpdate();
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur sauvegarde recommandation IA : " + e.getMessage());
        }
    }

    public synchronized void upsertTask(
            String taskId,
            String attemptId,
            String name,
            String taskType,
            String assignedNodeId,
            String status,
            int progressPercent,
            long createdAtMs,
            long startedAtMs,
            long completedAtMs,
            int retryCount,
            int maxRetries,
            String resultSummary,
            String historyText) {
        if (!available || connection == null) {
            return;
        }
        String sql = """
                INSERT INTO tasks(task_id, attempt_id, name, task_type, assigned_node_id, status, progress_percent,
                                  created_at_ms, started_at_ms, completed_at_ms, retry_count, max_retries, result_summary, history_text)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(task_id) DO UPDATE SET
                    attempt_id = excluded.attempt_id,
                    assigned_node_id = excluded.assigned_node_id,
                    status = excluded.status,
                    progress_percent = excluded.progress_percent,
                    started_at_ms = excluded.started_at_ms,
                    completed_at_ms = excluded.completed_at_ms,
                    retry_count = excluded.retry_count,
                    result_summary = excluded.result_summary,
                    history_text = excluded.history_text
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, taskId);
            ps.setString(2, attemptId);
            ps.setString(3, name);
            ps.setString(4, taskType);
            ps.setString(5, nonNull(assignedNodeId, ""));
            ps.setString(6, status);
            ps.setInt(7, progressPercent);
            ps.setLong(8, createdAtMs);
            ps.setLong(9, startedAtMs);
            ps.setLong(10, completedAtMs);
            ps.setInt(11, retryCount);
            ps.setInt(12, maxRetries);
            ps.setString(13, nonNull(resultSummary, ""));
            ps.setString(14, nonNull(historyText, ""));
            ps.executeUpdate();
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur sauvegarde tâche : " + e.getMessage());
        }
    }

    public synchronized List<PersistedTaskRecord> loadRecentTasks(int limit) {
        List<PersistedTaskRecord> list = new ArrayList<>();
        if (!available || connection == null) {
            return list;
        }
        int safeLimit = Math.max(1, Math.min(limit, 200));
        String sql = "SELECT * FROM tasks ORDER BY created_at_ms DESC LIMIT ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new PersistedTaskRecord(
                            rs.getString("task_id"),
                            rs.getString("attempt_id"),
                            rs.getString("name"),
                            rs.getString("task_type"),
                            rs.getString("assigned_node_id"),
                            rs.getString("status"),
                            rs.getInt("progress_percent"),
                            rs.getLong("created_at_ms"),
                            rs.getLong("started_at_ms"),
                            rs.getLong("completed_at_ms"),
                            rs.getInt("retry_count"),
                            rs.getInt("max_retries"),
                            rs.getString("result_summary"),
                            rs.getString("history_text")
                    ));
                }
            }
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur lecture tâches : " + e.getMessage());
        }
        return list;
    }

    public synchronized void upsertChaosExperiment(
            String experimentId,
            String experimentType,
            String targetNodeId,
            String status,
            long startedAtMs,
            long endedAtMs,
            long durationMs,
            String summary) {
        if (!available || connection == null) {
            return;
        }
        String sql = """
                INSERT INTO chaos_experiments(experiment_id, experiment_type, target_node_id, status, started_at_ms, ended_at_ms, duration_ms, summary)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(experiment_id) DO UPDATE SET
                    status = excluded.status,
                    ended_at_ms = excluded.ended_at_ms,
                    summary = excluded.summary
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, experimentId);
            ps.setString(2, experimentType);
            ps.setString(3, targetNodeId);
            ps.setString(4, status);
            ps.setLong(5, startedAtMs);
            ps.setLong(6, endedAtMs);
            ps.setLong(7, durationMs);
            ps.setString(8, nonNull(summary, ""));
            ps.executeUpdate();
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur sauvegarde expérience Chaos : " + e.getMessage());
        }
    }

    public synchronized List<PersistedChaosExperiment> loadRecentChaosExperiments(int limit) {
        List<PersistedChaosExperiment> list = new ArrayList<>();
        if (!available || connection == null) {
            return list;
        }
        int safeLimit = Math.max(1, Math.min(limit, 200));
        String sql = "SELECT * FROM chaos_experiments ORDER BY started_at_ms DESC LIMIT ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setInt(1, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new PersistedChaosExperiment(
                            rs.getString("experiment_id"),
                            rs.getString("experiment_type"),
                            rs.getString("target_node_id"),
                            rs.getString("status"),
                            rs.getLong("started_at_ms"),
                            rs.getLong("ended_at_ms"),
                            rs.getLong("duration_ms"),
                            rs.getString("summary")
                    ));
                }
            }
        } catch (SQLException e) {
            ChaosLogger.warn("SQLite", "Erreur lecture expériences Chaos : " + e.getMessage());
        }
        return list;
    }

    @Override
    public synchronized void close() {
        available = false;
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
            }
            connection = null;
        }
    }

    private static String nonNull(String value, String fallback) {
        return value == null ? fallback : value;
    }

    public record PersistedMlPrediction(
            String nodeId,
            long timestampMs,
            double anomalyScore,
            String verdict,
            String riskLevel,
            double riskScore,
            String modelVersion,
            String contributingMetrics
    ) {
    }

    public record PersistedTaskRecord(
            String taskId,
            String attemptId,
            String name,
            String taskType,
            String assignedNodeId,
            String status,
            int progressPercent,
            long createdAtMs,
            long startedAtMs,
            long completedAtMs,
            int retryCount,
            int maxRetries,
            String resultSummary,
            String historyText
    ) {
    }

    public record PersistedChaosExperiment(
            String experimentId,
            String experimentType,
            String targetNodeId,
            String status,
            long startedAtMs,
            long endedAtMs,
            long durationMs,
            String summary
    ) {
    }
}
