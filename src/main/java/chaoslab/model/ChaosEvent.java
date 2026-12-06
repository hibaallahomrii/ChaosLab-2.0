package chaoslab.model;

import java.io.Serializable;

/**
 * Événement horodaté produit par le coordinateur (transitions d'état, scénarios de panne, récupération).
 */
public final class ChaosEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private final long timestampMs;
    private final String nodeId;
    private final NodeEventType type;
    private final String message;
    private final long detectionDurationMs;
    private final String sourceChannel;

    public ChaosEvent(
            long timestampMs,
            String nodeId,
            NodeEventType type,
            String message,
            long detectionDurationMs,
            String sourceChannel) {
        this.timestampMs = timestampMs;
        this.nodeId = nodeId;
        this.type = type;
        this.message = message;
        this.detectionDurationMs = detectionDurationMs;
        this.sourceChannel = sourceChannel;
    }

    public long getTimestampMs() {
        return timestampMs;
    }

    public String getNodeId() {
        return nodeId;
    }

    public NodeEventType getType() {
        return type;
    }

    public String getMessage() {
        return message;
    }

    public long getDetectionDurationMs() {
        return detectionDurationMs;
    }

    public String getSourceChannel() {
        return sourceChannel;
    }
}
