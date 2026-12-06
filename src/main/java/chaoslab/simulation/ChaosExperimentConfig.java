package chaoslab.simulation;

import java.io.Serializable;

/**
 * Paramètres configurables d'une expérience Chaos avancée.
 */
public record ChaosExperimentConfig(
        ChaosExperimentType type,
        String targetNodeId,
        long startDelayMs,
        long durationMs,
        long injectedDelayMs,
        int packetLossPercent,
        int repetitions,
        String partitionGroup,
        boolean autoRestore
) implements Serializable {

    public ChaosExperimentConfig {
        if (type == null) {
            throw new IllegalArgumentException("Le type d'expérience est obligatoire.");
        }
        if (startDelayMs < 0L) {
            startDelayMs = 0L;
        }
        if (durationMs < 500L) {
            durationMs = 5000L;
        }
        if (injectedDelayMs < 0L) {
            injectedDelayMs = 0L;
        }
        if (packetLossPercent < 0) {
            packetLossPercent = 0;
        } else if (packetLossPercent > 100) {
            packetLossPercent = 100;
        }
        if (repetitions < 1) {
            repetitions = 1;
        } else if (repetitions > 10) {
            repetitions = 10;
        }
        if (partitionGroup == null || partitionGroup.isBlank()) {
            partitionGroup = "PARTITION-B";
        }
    }
}
