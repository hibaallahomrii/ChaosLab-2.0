package chaoslab.soa;

import chaoslab.model.NodeInfo;

import java.io.IOException;
import java.util.List;

/**
 * Service SOA de gestion du cycle de vie et du contrôle individuel des nœuds.
 */
public interface NodeManagementService {

    List<NodeInfo> getAllNodes();

    NodeInfo getNode(String nodeId);

    void startAllNodes() throws IOException;

    void stopAllNodes();

    void startNode(String nodeId) throws IOException;

    void stopNode(String nodeId) throws IOException;

    void restartNode(String nodeId) throws IOException;

    void restoreNode(String nodeId) throws IOException;

    void simulateNetworkLoss(String nodeId) throws IOException;
}
