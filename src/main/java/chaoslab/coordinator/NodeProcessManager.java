package chaoslab.coordinator;

import chaoslab.node.NodeControlChannel;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

/**
 * Gère le cycle de vie réel des 5 processus Java indépendants (Node-1 à Node-5),
 * ainsi que le contrôle TCP (perte réseau, délai, perte de paquets, partition, exécution de tâches).
 */
public final class NodeProcessManager implements AutoCloseable {

    private final Map<String, Process> managedProcesses = new ConcurrentHashMap<>();
    private final IntSupplier targetUdpPortSupplier;

    public NodeProcessManager() {
        this(() -> ChaosConfig.UDP_HEARTBEAT_PORT);
    }

    public NodeProcessManager(IntSupplier targetUdpPortSupplier) {
        this.targetUdpPortSupplier = targetUdpPortSupplier;
    }

    public synchronized long startNodeProcess(String nodeId, long heartbeatIntervalMs) throws IOException {
        return startNodeProcess(nodeId, heartbeatIntervalMs, true);
    }

    public synchronized long startNodeProcess(
            String nodeId,
            long heartbeatIntervalMs,
            boolean checkControlChannel) throws IOException {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Nœud inconnu : " + nodeId);
        }

        Process existing = managedProcesses.get(nodeId);
        if (existing != null && !existing.isAlive()) {
            managedProcesses.remove(nodeId);
        }

        if (checkControlChannel) {
            Optional<String> ping = NodeControlChannel.sendCommand(nodeId, "PING");
            if (ping.isPresent()) {
                NodeControlChannel.sendCommand(nodeId, "SET_INTERVAL " + heartbeatIntervalMs);
                NodeControlChannel.sendCommand(nodeId, "CLEAR_CHAOS");
                ChaosLogger.info("ProcessManager", nodeId + " déjà actif (" + ping.get() + "), réseau rétabli");
                String[] parts = ping.get().split("\\|", -1);
                return parts.length >= 2 ? parseLongSafe(parts[1], -1L) : -1L;
            }
        }

        String javaExe = ChaosConfig.resolveJavaExecutable();
        String classpath = ChaosConfig.resolveNodeClasspath();
        int udpPort = targetUdpPortSupplier.getAsInt();

        ProcessBuilder pb = new ProcessBuilder(
                javaExe,
                "-cp",
                classpath,
                "chaoslab.app.NodeMain",
                nodeId,
                String.valueOf(heartbeatIntervalMs),
                ChaosConfig.COORDINATOR_HOST,
                String.valueOf(udpPort)
        );
        pb.inheritIO();

        Process process = pb.start();
        managedProcesses.put(nodeId, process);
        ChaosLogger.info("ProcessManager", "Processus JVM indépendant démarré pour " + nodeId
                + " (PID=" + process.pid() + ", cp=" + classpath + ")");
        return process.pid();
    }

    public synchronized void stopNodeProcess(String nodeId) {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Nœud inconnu : " + nodeId);
        }

        NodeControlChannel.sendCommand(nodeId, "SHUTDOWN");

        Process process = managedProcesses.remove(nodeId);
        if (process != null && process.isAlive()) {
            try {
                if (!process.waitFor(1200L, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly();
                    process.waitFor(800L, TimeUnit.MILLISECONDS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
            ChaosLogger.info("ProcessManager", "Processus arrêté pour " + nodeId + " (PID=" + process.pid() + ")");
        } else {
            ChaosLogger.info("ProcessManager", "Commande SHUTDOWN envoyée à " + nodeId);
        }
    }

    public boolean simulateNetworkLoss(String nodeId) {
        Optional<String> reply = NodeControlChannel.sendCommand(nodeId, "DROP_NETWORK");
        boolean ok = reply.isPresent() && reply.get().startsWith("OK");
        if (ok) {
            ChaosLogger.warn("ProcessManager", "Perte réseau simulée sur " + nodeId + " (processus maintenu actif)");
        } else {
            ChaosLogger.warn("ProcessManager", "Impossible de simuler la perte réseau : " + nodeId + " est injoignable");
        }
        return ok;
    }

    public boolean resumeNetwork(String nodeId) {
        Optional<String> reply = NodeControlChannel.sendCommand(nodeId, "RESUME_NETWORK");
        return reply.isPresent() && reply.get().startsWith("OK");
    }

    public boolean setNetworkDelay(String nodeId, long delayMs) {
        Optional<String> reply = NodeControlChannel.sendCommand(nodeId, "SET_DELAY " + Math.max(0L, delayMs));
        return reply.isPresent() && reply.get().startsWith("OK");
    }

    public boolean setPacketLoss(String nodeId, int lossPercent) {
        int clamped = Math.max(0, Math.min(100, lossPercent));
        Optional<String> reply = NodeControlChannel.sendCommand(nodeId, "SET_LOSS " + clamped);
        return reply.isPresent() && reply.get().startsWith("OK");
    }

    public boolean setPartition(String nodeId, String group, boolean blockCoordinatorLink) {
        String safeGroup = group == null ? "" : group.replace('|', '_').trim();
        Optional<String> reply = NodeControlChannel.sendCommand(
                nodeId, "SET_PARTITION " + safeGroup + "|" + blockCoordinatorLink);
        return reply.isPresent() && reply.get().startsWith("OK");
    }

    public boolean clearChaos(String nodeId) {
        Optional<String> reply = NodeControlChannel.sendCommand(nodeId, "CLEAR_CHAOS");
        return reply.isPresent() && reply.get().startsWith("OK");
    }

    public boolean submitTaskToNode(String nodeId, String taskId, String attemptId, String taskType, int workloadSteps) {
        Optional<String> reply = NodeControlChannel.sendCommand(
                nodeId,
                "EXECUTE_TASK|" + taskId + "|" + attemptId + "|" + taskType + "|" + workloadSteps
        );
        return reply.isPresent() && "ACCEPTED".equals(reply.get().trim());
    }

    public Optional<String> queryTaskStatusOnNode(String nodeId, String taskId) {
        return NodeControlChannel.sendCommand(nodeId, "TASK_STATUS|" + taskId);
    }

    public boolean cancelTaskOnNode(String nodeId, String taskId) {
        Optional<String> reply = NodeControlChannel.sendCommand(nodeId, "CANCEL_TASK|" + taskId);
        return reply.isPresent() && reply.get().startsWith("OK");
    }

    public void updateHeartbeatIntervalOnRunningNodes(long intervalMs) {
        for (String nodeId : ChaosConfig.NODE_IDS) {
            NodeControlChannel.sendCommand(nodeId, "SET_INTERVAL " + intervalMs);
        }
    }

    public RuntimeNodeStatus probeNodeRuntime(String nodeId) {
        Process p = managedProcesses.get(nodeId);
        if (p != null && !p.isAlive()) {
            managedProcesses.remove(nodeId);
        }
        Optional<String> ping = NodeControlChannel.sendCommand(nodeId, "PING");
        if (ping.isPresent()) {
            String[] parts = ping.get().split("\\|", -1);
            long pid = parts.length >= 2 ? parseLongSafe(parts[1], -1L) : -1L;
            boolean dropped = parts.length >= 3 && Boolean.parseBoolean(parts[2]);
            return new RuntimeNodeStatus(true, pid, dropped);
        }
        if (p != null && p.isAlive()) {
            return new RuntimeNodeStatus(true, p.pid(), false);
        }
        return new RuntimeNodeStatus(false, -1L, false);
    }

    public synchronized void stopAllNodes() {
        for (String nodeId : ChaosConfig.NODE_IDS) {
            stopNodeProcess(nodeId);
        }
    }

    @Override
    public void close() {
        stopAllNodes();
    }

    private static long parseLongSafe(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public record RuntimeNodeStatus(boolean processRunning, long pid, boolean networkDropped) {
    }
}
