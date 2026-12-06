package chaoslab.api.dto;

/**
 * Corps de requête REST pour mettre à jour les seuils configurables du détecteur de pannes.
 */
public record DetectorConfigRequest(
        long heartbeatIntervalMs,
        long suspectThresholdMs,
        long failedThresholdMs
) {
}
