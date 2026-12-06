package chaoslab.soa.impl;

import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.model.NodeInfo;
import chaoslab.soa.NodeManagementService;
import chaoslab.soa.NodeNotFoundException;
import chaoslab.util.ChaosConfig;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.List;

/**
 * Implémentation SOA du service de gestion des nœuds, directement reliée au {@link CoordinatorEngine}.
 */
@Service
public class DefaultNodeManagementService implements NodeManagementService {

    private final CoordinatorEngine engine;

    public DefaultNodeManagementService(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @Override
    public List<NodeInfo> getAllNodes() {
        return engine.getNodeStatuses();
    }

    @Override
    public NodeInfo getNode(String nodeId) {
        validateNodeId(nodeId);
        return engine.getNodeStatuses().stream()
                .filter(n -> n.getNodeId().equals(nodeId))
                .findFirst()
                .orElseThrow(() -> new NodeNotFoundException(nodeId));
    }

    @Override
    public void startAllNodes() throws IOException {
        engine.startSimulation();
    }

    @Override
    public void stopAllNodes() {
        engine.stopSimulation();
    }

    @Override
    public void startNode(String nodeId) throws IOException {
        validateNodeId(nodeId);
        engine.startNode(nodeId);
    }

    @Override
    public void stopNode(String nodeId) throws IOException {
        validateNodeId(nodeId);
        engine.stopNode(nodeId);
    }

    @Override
    public void restartNode(String nodeId) throws IOException {
        validateNodeId(nodeId);
        engine.restartNode(nodeId);
    }

    @Override
    public void restoreNode(String nodeId) throws IOException {
        validateNodeId(nodeId);
        engine.restartNode(nodeId);
    }

    @Override
    public void simulateNetworkLoss(String nodeId) throws IOException {
        validateNodeId(nodeId);
        engine.simulateNetworkFailure(nodeId);
    }

    private static void validateNodeId(String nodeId) {
        if (!ChaosConfig.isValidNodeId(nodeId)) {
            throw new NodeNotFoundException(nodeId);
        }
    }
}
