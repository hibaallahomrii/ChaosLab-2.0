package chaoslab.persistence;

import java.io.Serializable;

/**
 * Enregistrement persistant d'un incident ou d'une transition majeure du cluster.
 */
public record IncidentRecord(
        long id,
        long timestampMs,
        String nodeId,
        String eventType,
        String message,
        long detectionDurationMs,
        long recoveryDurationMs,
        String sourceChannel
) implements Serializable {
}
