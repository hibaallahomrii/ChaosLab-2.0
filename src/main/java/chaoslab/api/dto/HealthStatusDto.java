package chaoslab.api.dto;

/**
 * État de santé global des interfaces distribuées du coordinateur SOA.
 */
public record HealthStatusDto(
        String status,
        boolean simulationRunning,
        int udpPort,
        int rmiPort,
        boolean jmsActive,
        int restPort,
        int activeNodes,
        long timestampMs
) {
}
