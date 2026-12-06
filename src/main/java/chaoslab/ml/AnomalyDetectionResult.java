package chaoslab.ml;

import java.io.Serializable;
import java.util.List;

/**
 * Résultat d'une inférence Isolation Forest pour un nœud donné.
 */
public record AnomalyDetectionResult(
        String nodeId,
        long timestampMs,
        double anomalyScore,
        String verdict,
        List<String> contributingMetrics,
        String modelVersion,
        String confidenceNote
) implements Serializable {
}
