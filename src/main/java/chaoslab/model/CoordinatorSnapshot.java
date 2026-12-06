package chaoslab.model;

import java.io.Serializable;
import java.util.List;

/**
 * Instantané complet de l'état du système distribué récupéré via RMI.
 */
public final class CoordinatorSnapshot implements Serializable {
    private static final long serialVersionUID = 1L;

    private final boolean simulationRunning;
    private final boolean jmsActive;
    private final FailureDetectorConfig config;
    private final List<NodeInfo> nodes;
    private final List<ChaosEvent> recentEvents;
    private final long coordinatorTimestampMs;

    public CoordinatorSnapshot(
            boolean simulationRunning,
            boolean jmsActive,
            FailureDetectorConfig config,
            List<NodeInfo> nodes,
            List<ChaosEvent> recentEvents,
            long coordinatorTimestampMs) {
        this.simulationRunning = simulationRunning;
        this.jmsActive = jmsActive;
        this.config = config;
        this.nodes = List.copyOf(nodes);
        this.recentEvents = List.copyOf(recentEvents);
        this.coordinatorTimestampMs = coordinatorTimestampMs;
    }

    public boolean isSimulationRunning() {
        return simulationRunning;
    }

    public boolean isJmsActive() {
        return jmsActive;
    }

    public FailureDetectorConfig getConfig() {
        return config;
    }

    public List<NodeInfo> getNodes() {
        return nodes;
    }

    public List<ChaosEvent> getRecentEvents() {
        return recentEvents;
    }

    public long getCoordinatorTimestampMs() {
        return coordinatorTimestampMs;
    }
}
