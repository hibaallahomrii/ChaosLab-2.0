package chaoslab.simulation;

import java.io.Serializable;

/**
 * État et journal d'exécution d'une expérience Chaos planifiée.
 */
public record ChaosExperimentRun(
        String experimentId,
        ChaosExperimentType type,
        String targetNodeId,
        String status,
        long startedAtMs,
        long endedAtMs,
        long durationMs,
        String summary
) implements Serializable {
}
