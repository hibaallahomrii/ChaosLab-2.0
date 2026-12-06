package chaoslab.simulation;

import chaoslab.coordinator.FailureDetectorService;
import chaoslab.coordinator.NodeProcessManager;
import chaoslab.model.ChaosEvent;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Orchestre l'exécution des scénarios de démarrage, de panne (crash processus, perte réseau,
 * délai, perte de paquets, partition) et de récupération des nœuds.
 */
public final class SimulationManager {

    private static final long STARTUP_AWAIT_TIMEOUT_MS = 4000L;
    private static final long STARTUP_POLL_INTERVAL_MS = 50L;

    private final NodeProcessManager processManager;
    private final FailureDetectorService failureDetector;
    private final Consumer<ChaosEvent> eventSink;

    public SimulationManager(
            NodeProcessManager processManager,
            FailureDetectorService failureDetector,
            Consumer<ChaosEvent> eventSink) {
        this.processManager = processManager;
        this.failureDetector = failureDetector;
        this.eventSink = eventSink;
    }

    public void startAllNodes() throws IOException {
        long intervalMs = failureDetector.getConfig().getHeartbeatIntervalMs();
        List<String> nodesToAwait = new ArrayList<>();

        for (String nodeId : ChaosConfig.NODE_IDS) {
            NodeInfo current = failureDetector.getNodeStatus(nodeId);
            if (current != null && current.getState() == NodeState.ACTIVE && current.isProcessRunning() && !current.isNetworkPartitioned()) {
                continue;
            }
            if (current != null && (current.getState() == NodeState.FAILED || current.getState() == NodeState.SUSPECT)) {
                failureDetector.markNodeRecovering(nodeId);
            }
            long pid = processManager.startNodeProcess(nodeId, intervalMs);
            if (pid > 0L) {
                failureDetector.syncRuntimeMetadata(nodeId, true, pid, false);
            }
            nodesToAwait.add(nodeId);
        }

        awaitNodesActive(nodesToAwait, STARTUP_AWAIT_TIMEOUT_MS);

        emit(new ChaosEvent(
                System.currentTimeMillis(),
                "CLUSTER",
                NodeEventType.SIMULATION_STARTED,
                "Simulation démarrée : 5 processus nœuds actifs (intervalle=" + intervalMs + " ms)",
                -1L,
                "COORDINATOR"
        ));
    }

    public void startSingleNode(String nodeId) throws IOException {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Identifiant de nœud invalide : " + nodeId);
        }
        NodeInfo current = failureDetector.getNodeStatus(nodeId);
        if (current != null && (current.getState() == NodeState.FAILED || current.getState() == NodeState.SUSPECT)) {
            failureDetector.markNodeRecovering(nodeId);
        }
        long intervalMs = failureDetector.getConfig().getHeartbeatIntervalMs();
        long pid = processManager.startNodeProcess(nodeId, intervalMs);
        if (pid > 0L) {
            failureDetector.syncRuntimeMetadata(nodeId, true, pid, false);
        }
        awaitNodesActive(List.of(nodeId), STARTUP_AWAIT_TIMEOUT_MS);
    }

    public void stopAllNodes() {
        processManager.stopAllNodes();
        failureDetector.resetAllToStopped();
        emit(new ChaosEvent(
                System.currentTimeMillis(),
                "CLUSTER",
                NodeEventType.SIMULATION_STOPPED,
                "Simulation arrêtée : tous les nœuds ont été stoppés",
                -1L,
                "COORDINATOR"
        ));
    }

    /**
     * Scénario 1 : Arrête réellement le processus OS du nœud ciblé.
     * Scénario 2 : Suspend les heartbeats UDP tout en maintenant le processus actif.
     */
    public void executeScenario(SimulationScenario scenario, String nodeId) throws IOException {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Identifiant de nœud invalide : " + nodeId);
        }
        switch (scenario) {
            case NODE_PROCESS_CRASH -> {
                processManager.stopNodeProcess(nodeId);
                failureDetector.markProcessStoppedFlag(nodeId, -1L);
                ChaosLogger.info("Simulation", "Scénario 1 exécuté sur " + nodeId + " (processus arrêté)");
            }
            case SIMULATED_NETWORK_LOSS -> {
                boolean dropped = processManager.simulateNetworkLoss(nodeId);
                if (!dropped) {
                    throw new IllegalStateException("Impossible de simuler une perte réseau : " + nodeId + " n'est pas actif");
                }
                failureDetector.markNetworkPartitionedFlag(nodeId, true);
                emit(new ChaosEvent(
                        System.currentTimeMillis(),
                        nodeId,
                        NodeEventType.NETWORK_PARTITIONED,
                        "Perte réseau simulée sur " + nodeId + " (processus toujours actif, heartbeats suspendus)",
                        -1L,
                        "COORDINATOR"
                ));
            }
        }
    }

    /**
     * Restaure un nœud : rétablit le réseau/efface le chaos s'il tournait encore, ou relance un nouveau processus JVM.
     */
    public void restoreNode(String nodeId) throws IOException {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Identifiant de nœud invalide : " + nodeId);
        }
        failureDetector.markNodeRecovering(nodeId);

        NodeProcessManager.RuntimeNodeStatus runtime = processManager.probeNodeRuntime(nodeId);
        if (runtime.processRunning()) {
            processManager.clearChaos(nodeId);
            processManager.resumeNetwork(nodeId);
            failureDetector.updateChaosMetadata(nodeId, "", 0L, 0);
            failureDetector.syncRuntimeMetadata(nodeId, true, runtime.pid(), false);
            emit(new ChaosEvent(
                    System.currentTimeMillis(),
                    nodeId,
                    NodeEventType.NETWORK_RESTORED,
                    "Réseau rétabli pour " + nodeId + " (PID=" + runtime.pid() + ")",
                    -1L,
                    "COORDINATOR"
            ));
        } else {
            long intervalMs = failureDetector.getConfig().getHeartbeatIntervalMs();
            long pid = processManager.startNodeProcess(nodeId, intervalMs, false);
            failureDetector.updateChaosMetadata(nodeId, "", 0L, 0);
            if (pid > 0L) {
                failureDetector.syncRuntimeMetadata(nodeId, true, pid, false);
            }
        }
        awaitNodesActive(List.of(nodeId), STARTUP_AWAIT_TIMEOUT_MS);
    }

    public boolean probeAndSyncNode(String nodeId) {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Identifiant de nœud invalide : " + nodeId);
        }
        NodeProcessManager.RuntimeNodeStatus runtime = processManager.probeNodeRuntime(nodeId);
        failureDetector.syncRuntimeMetadata(nodeId, runtime.processRunning(), runtime.pid(), runtime.networkDropped());
        emit(new ChaosEvent(
                System.currentTimeMillis(),
                nodeId,
                NodeEventType.AI_RECOMMENDATION,
                "Diagnostic TCP exécuté sur " + nodeId + " : processRunning=" + runtime.processRunning()
                        + (runtime.pid() > 0 ? ", PID=" + runtime.pid() : "")
                        + ", networkDropped=" + runtime.networkDropped(),
                -1L,
                "COORDINATOR"
        ));
        return runtime.processRunning();
    }

    public boolean applyNetworkDelay(String nodeId, long delayMs) {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Identifiant de nœud invalide : " + nodeId);
        }
        boolean ok = processManager.setNetworkDelay(nodeId, delayMs);
        if (!ok) {
            throw new IllegalStateException("Impossible d'appliquer le délai réseau : " + nodeId + " est injoignable.");
        }
        NodeInfo current = failureDetector.getNodeStatus(nodeId);
        failureDetector.updateChaosMetadata(
                nodeId,
                current != null ? current.getPartitionGroup() : "",
                delayMs,
                current != null ? current.getSimulatedPacketLossPercent() : 0
        );
        return true;
    }

    public boolean applyPacketLoss(String nodeId, int packetLossPercent) {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Identifiant de nœud invalide : " + nodeId);
        }
        boolean ok = processManager.setPacketLoss(nodeId, packetLossPercent);
        if (!ok) {
            throw new IllegalStateException("Impossible d'appliquer la perte de paquets : " + nodeId + " est injoignable.");
        }
        NodeInfo current = failureDetector.getNodeStatus(nodeId);
        failureDetector.updateChaosMetadata(
                nodeId,
                current != null ? current.getPartitionGroup() : "",
                current != null ? current.getSimulatedDelayMs() : 0L,
                packetLossPercent
        );
        return true;
    }

    public boolean applyNetworkPartition(String nodeId, String group, boolean blockCoordinator) {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Identifiant de nœud invalide : " + nodeId);
        }
        boolean ok = processManager.setPartition(nodeId, group, blockCoordinator);
        if (!ok) {
            throw new IllegalStateException("Impossible de partitionner " + nodeId + " : nœud injoignable.");
        }
        failureDetector.markNetworkPartitionedFlag(nodeId, blockCoordinator);
        NodeInfo current = failureDetector.getNodeStatus(nodeId);
        failureDetector.updateChaosMetadata(
                nodeId,
                group,
                current != null ? current.getSimulatedDelayMs() : 0L,
                current != null ? current.getSimulatedPacketLossPercent() : 0
        );
        return true;
    }

    public boolean clearChaosOnNode(String nodeId) {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new IllegalArgumentException("Identifiant de nœud invalide : " + nodeId);
        }
        boolean ok = processManager.clearChaos(nodeId);
        failureDetector.updateChaosMetadata(nodeId, "", 0L, 0);
        failureDetector.markNetworkPartitionedFlag(nodeId, false);
        return ok;
    }

    private void awaitNodesActive(List<String> nodeIds, long timeoutMs) {
        if (nodeIds == null || nodeIds.isEmpty()) {
            return;
        }
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            boolean allActive = true;
            for (String id : nodeIds) {
                NodeInfo info = failureDetector.getNodeStatus(id);
                if (info == null || info.getState() != NodeState.ACTIVE) {
                    allActive = false;
                    break;
                }
            }
            if (allActive) {
                return;
            }
            try {
                Thread.sleep(STARTUP_POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void emit(ChaosEvent event) {
        if (eventSink != null) {
            eventSink.accept(event);
        }
    }
}
