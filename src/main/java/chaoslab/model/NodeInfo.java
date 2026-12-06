package chaoslab.model;

import java.io.Serializable;

/**
 * Représentation immuable (snapshot) de l'état courant et des métriques temps réel d'un nœud,
 * transmise par Java RMI à l'interface graphique et exposée via l'API REST SOA.
 */
public final class NodeInfo implements Serializable {
    private static final long serialVersionUID = 2L;

    private final String nodeId;
    private final NodeState state;
    private final long lastHeartbeatTimestampMs;
    private final long lastSequenceNumber;
    private final long lastDetectionDurationMs;
    private final boolean networkPartitioned;
    private final boolean processRunning;
    private final long pid;
    private final long totalHeartbeatsReceived;
    private final String ipAddress;
    private final int failureCount;
    private final double availabilityPercent;

    // ChaosLab 2.0 : métriques temps réel, chaos, ML & tâches
    private final double latencyMs;
    private final long missingHeartbeatCount;
    private final double packetLossRatePercent;
    private final int reconnectionCount;
    private final double cpuUsagePercent;
    private final double memoryUsagePercent;
    private final long uptimeMs;
    private final String partitionGroup;
    private final long simulatedDelayMs;
    private final int simulatedPacketLossPercent;
    private final double anomalyScore;
    private final String riskLevel;
    private final int activeTaskCount;

    public NodeInfo(
            String nodeId,
            NodeState state,
            long lastHeartbeatTimestampMs,
            long lastSequenceNumber,
            long lastDetectionDurationMs,
            boolean networkPartitioned,
            boolean processRunning,
            long pid,
            long totalHeartbeatsReceived) {
        this(
                nodeId,
                state,
                lastHeartbeatTimestampMs,
                lastSequenceNumber,
                lastDetectionDurationMs,
                networkPartitioned,
                processRunning,
                pid,
                totalHeartbeatsReceived,
                "—",
                0,
                -1.0
        );
    }

    public NodeInfo(
            String nodeId,
            NodeState state,
            long lastHeartbeatTimestampMs,
            long lastSequenceNumber,
            long lastDetectionDurationMs,
            boolean networkPartitioned,
            boolean processRunning,
            long pid,
            long totalHeartbeatsReceived,
            String ipAddress,
            int failureCount,
            double availabilityPercent) {
        this(
                nodeId,
                state,
                lastHeartbeatTimestampMs,
                lastSequenceNumber,
                lastDetectionDurationMs,
                networkPartitioned,
                processRunning,
                pid,
                totalHeartbeatsReceived,
                ipAddress,
                failureCount,
                availabilityPercent,
                -1.0,
                0L,
                0.0,
                0,
                -1.0,
                -1.0,
                0L,
                "",
                0L,
                0,
                -1.0,
                "LOW",
                0
        );
    }

    public NodeInfo(
            String nodeId,
            NodeState state,
            long lastHeartbeatTimestampMs,
            long lastSequenceNumber,
            long lastDetectionDurationMs,
            boolean networkPartitioned,
            boolean processRunning,
            long pid,
            long totalHeartbeatsReceived,
            String ipAddress,
            int failureCount,
            double availabilityPercent,
            double latencyMs,
            long missingHeartbeatCount,
            double packetLossRatePercent,
            int reconnectionCount,
            double cpuUsagePercent,
            double memoryUsagePercent,
            long uptimeMs,
            String partitionGroup,
            long simulatedDelayMs,
            int simulatedPacketLossPercent,
            double anomalyScore,
            String riskLevel,
            int activeTaskCount) {
        this.nodeId = nodeId;
        this.state = state;
        this.lastHeartbeatTimestampMs = lastHeartbeatTimestampMs;
        this.lastSequenceNumber = lastSequenceNumber;
        this.lastDetectionDurationMs = lastDetectionDurationMs;
        this.networkPartitioned = networkPartitioned;
        this.processRunning = processRunning;
        this.pid = pid;
        this.totalHeartbeatsReceived = totalHeartbeatsReceived;
        this.ipAddress = (ipAddress == null || ipAddress.isBlank()) ? "—" : ipAddress;
        this.failureCount = failureCount;
        this.availabilityPercent = availabilityPercent;
        this.latencyMs = latencyMs;
        this.missingHeartbeatCount = missingHeartbeatCount;
        this.packetLossRatePercent = packetLossRatePercent;
        this.reconnectionCount = reconnectionCount;
        this.cpuUsagePercent = cpuUsagePercent;
        this.memoryUsagePercent = memoryUsagePercent;
        this.uptimeMs = uptimeMs;
        this.partitionGroup = partitionGroup == null ? "" : partitionGroup;
        this.simulatedDelayMs = simulatedDelayMs;
        this.simulatedPacketLossPercent = simulatedPacketLossPercent;
        this.anomalyScore = anomalyScore;
        this.riskLevel = (riskLevel == null || riskLevel.isBlank()) ? "LOW" : riskLevel;
        this.activeTaskCount = activeTaskCount;
    }

    public NodeInfo withEnrichment(double anomalyScore, String riskLevel, int activeTaskCount) {
        return new NodeInfo(
                nodeId, state, lastHeartbeatTimestampMs, lastSequenceNumber, lastDetectionDurationMs,
                networkPartitioned, processRunning, pid, totalHeartbeatsReceived, ipAddress,
                failureCount, availabilityPercent, latencyMs, missingHeartbeatCount, packetLossRatePercent,
                reconnectionCount, cpuUsagePercent, memoryUsagePercent, uptimeMs, partitionGroup,
                simulatedDelayMs, simulatedPacketLossPercent, anomalyScore, riskLevel, activeTaskCount
        );
    }

    public String getNodeId() {
        return nodeId;
    }

    public NodeState getState() {
        return state;
    }

    public long getLastHeartbeatTimestampMs() {
        return lastHeartbeatTimestampMs;
    }

    public long getLastSequenceNumber() {
        return lastSequenceNumber;
    }

    public long getLastDetectionDurationMs() {
        return lastDetectionDurationMs;
    }

    public boolean isNetworkPartitioned() {
        return networkPartitioned;
    }

    public boolean isProcessRunning() {
        return processRunning;
    }

    public long getPid() {
        return pid;
    }

    public long getTotalHeartbeatsReceived() {
        return totalHeartbeatsReceived;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public int getFailureCount() {
        return failureCount;
    }

    public double getAvailabilityPercent() {
        return availabilityPercent;
    }

    public double getLatencyMs() {
        return latencyMs;
    }

    public long getMissingHeartbeatCount() {
        return missingHeartbeatCount;
    }

    public double getPacketLossRatePercent() {
        return packetLossRatePercent;
    }

    public int getReconnectionCount() {
        return reconnectionCount;
    }

    public double getCpuUsagePercent() {
        return cpuUsagePercent;
    }

    public double getMemoryUsagePercent() {
        return memoryUsagePercent;
    }

    public long getUptimeMs() {
        return uptimeMs;
    }

    public String getPartitionGroup() {
        return partitionGroup;
    }

    public long getSimulatedDelayMs() {
        return simulatedDelayMs;
    }

    public int getSimulatedPacketLossPercent() {
        return simulatedPacketLossPercent;
    }

    public double getAnomalyScore() {
        return anomalyScore;
    }

    public String getRiskLevel() {
        return riskLevel;
    }

    public int getActiveTaskCount() {
        return activeTaskCount;
    }
}
