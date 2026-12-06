package chaoslab.ml;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Vecteur de caractéristiques horodaté collecté pour un nœud afin d'alimenter
 * la détection d'anomalies (Isolation Forest) et l'évaluation du risque.
 * Les métriques système indisponibles portent la valeur -1.0.
 */
public record FeatureVector(
        String nodeId,
        long timestampMs,
        long heartbeatIntervalMs,
        double networkLatencyMs,
        long missingHeartbeatCount,
        int reconnectionCount,
        double packetLossRatePercent,
        double cpuUsagePercent,
        double memoryUsagePercent,
        long nodeUptimeMs,
        String previousState,
        int failureHistoryCount
) implements Serializable {

    /**
     * Convertit le vecteur en tableau numérique de 6 caractéristiques stables pour Isolation Forest :
     * [ratioJitterIntervalle, latenceMs, heartbeatsManquants, reconnexions, tauxPertePaquets, pannesCumulées]
     */
    public double[] toModelFeatures(long expectedIntervalMs) {
        double baseInterval = Math.max(100.0, expectedIntervalMs);
        double intervalDeviation = Math.abs(heartbeatIntervalMs - baseInterval) / baseInterval;
        double safeLatency = networkLatencyMs >= 0.0 ? networkLatencyMs : 0.0;
        return new double[]{
                intervalDeviation,
                safeLatency,
                (double) Math.max(0L, missingHeartbeatCount),
                (double) Math.max(0, reconnectionCount),
                Math.max(0.0, packetLossRatePercent),
                (double) Math.max(0, failureHistoryCount)
        };
    }

    public List<String> listUnavailableMetrics() {
        List<String> missing = new ArrayList<>();
        if (networkLatencyMs < 0.0) {
            missing.add("Latence réseau");
        }
        if (cpuUsagePercent < 0.0) {
            missing.add("CPU usage");
        }
        if (memoryUsagePercent < 0.0) {
            missing.add("Memory usage");
        }
        return missing;
    }
}
