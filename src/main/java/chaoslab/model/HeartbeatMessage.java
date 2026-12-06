package chaoslab.model;

import java.io.Serializable;
import java.util.Objects;

/**
 * Message heartbeat transmis périodiquement par UDP d'un nœud vers le coordinateur.
 * Contient obligatoirement l'identifiant du nœud, un numéro de séquence monotone et un horodatage,
 * ainsi que des métriques système optionnelles (CPU/RAM si disponibles) et une signature HMAC optionnelle.
 */
public final class HeartbeatMessage implements Serializable {
    private static final long serialVersionUID = 2L;

    private final String nodeId;
    private final long sequenceNumber;
    private final long timestampMillis;
    private final long pid;
    private final String sourceIp;
    private final double cpuUsagePercent;
    private final double memoryUsagePercent;
    private final String hmacSignature;

    public HeartbeatMessage(String nodeId, long sequenceNumber, long timestampMillis) {
        this(nodeId, sequenceNumber, timestampMillis, -1L, "", -1.0, -1.0, "");
    }

    public HeartbeatMessage(String nodeId, long sequenceNumber, long timestampMillis, long pid) {
        this(nodeId, sequenceNumber, timestampMillis, pid, "", -1.0, -1.0, "");
    }

    public HeartbeatMessage(String nodeId, long sequenceNumber, long timestampMillis, long pid, String sourceIp) {
        this(nodeId, sequenceNumber, timestampMillis, pid, sourceIp, -1.0, -1.0, "");
    }

    public HeartbeatMessage(
            String nodeId,
            long sequenceNumber,
            long timestampMillis,
            long pid,
            String sourceIp,
            double cpuUsagePercent,
            double memoryUsagePercent,
            String hmacSignature) {
        this.nodeId = Objects.requireNonNull(nodeId, "nodeId ne doit pas être null");
        this.sequenceNumber = sequenceNumber;
        this.timestampMillis = timestampMillis;
        this.pid = pid;
        this.sourceIp = sourceIp == null ? "" : sourceIp;
        this.cpuUsagePercent = cpuUsagePercent;
        this.memoryUsagePercent = memoryUsagePercent;
        this.hmacSignature = hmacSignature == null ? "" : hmacSignature;
    }

    public HeartbeatMessage withSourceIp(String ip) {
        return new HeartbeatMessage(nodeId, sequenceNumber, timestampMillis, pid, ip,
                cpuUsagePercent, memoryUsagePercent, hmacSignature);
    }

    public HeartbeatMessage withHmacSignature(String signature) {
        return new HeartbeatMessage(nodeId, sequenceNumber, timestampMillis, pid, sourceIp,
                cpuUsagePercent, memoryUsagePercent, signature);
    }

    public String getNodeId() {
        return nodeId;
    }

    public long getSequenceNumber() {
        return sequenceNumber;
    }

    public long getTimestampMillis() {
        return timestampMillis;
    }

    public long getPid() {
        return pid;
    }

    public String getSourceIp() {
        return sourceIp;
    }

    public double getCpuUsagePercent() {
        return cpuUsagePercent;
    }

    public double getMemoryUsagePercent() {
        return memoryUsagePercent;
    }

    public String getHmacSignature() {
        return hmacSignature;
    }

    @Override
    public String toString() {
        return "HeartbeatMessage{nodeId='" + nodeId + "', seq=" + sequenceNumber
                + ", ts=" + timestampMillis + ", pid=" + pid + '}';
    }
}
