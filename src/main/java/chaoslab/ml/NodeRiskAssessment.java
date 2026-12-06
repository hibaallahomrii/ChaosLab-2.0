package chaoslab.ml;

import java.io.Serializable;
import java.util.List;

/**
 * Évaluation transparente du risque d'un nœud, séparant clairement le score heuristique,
 * le score d'anomalie Isolation Forest et le niveau de confiance du modèle.
 */
public record NodeRiskAssessment(
        String nodeId,
        RiskLevel riskLevel,
        double riskScore,
        double anomalyScore,
        String modelConfidence,
        List<String> factors,
        long timestampMs
) implements Serializable {
}
