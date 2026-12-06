package chaoslab.api;

import chaoslab.api.dto.ApiResponse;
import chaoslab.model.NodeInfo;
import chaoslab.soa.NodeManagementService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 * Contrôleur REST SOA pour la gestion et le contrôle des cinq nœuds indépendants.
 */
@RestController
@RequestMapping("/api/nodes")
public class NodeManagementController {

    private final NodeManagementService nodeService;

    public NodeManagementController(NodeManagementService nodeService) {
        this.nodeService = nodeService;
    }

    @GetMapping
    public ApiResponse<List<NodeInfo>> listNodes() {
        return ApiResponse.ok("Liste des nœuds récupérée", nodeService.getAllNodes());
    }

    @GetMapping("/{id}")
    public ApiResponse<NodeInfo> getNode(@PathVariable("id") String nodeId) {
        return ApiResponse.ok("État du nœud " + nodeId, nodeService.getNode(nodeId));
    }

    @PostMapping("/start")
    public ApiResponse<List<NodeInfo>> startAll() throws IOException {
        nodeService.startAllNodes();
        return ApiResponse.ok("Simulation démarrée : 5 nœuds lancés", nodeService.getAllNodes());
    }

    @PostMapping("/stop")
    public ApiResponse<List<NodeInfo>> stopAll() {
        nodeService.stopAllNodes();
        return ApiResponse.ok("Simulation arrêtée : tous les nœuds stoppés", nodeService.getAllNodes());
    }

    @PostMapping("/{id}/start")
    public ApiResponse<NodeInfo> startNode(@PathVariable("id") String nodeId) throws IOException {
        nodeService.startNode(nodeId);
        return ApiResponse.ok("Démarrage demandé pour " + nodeId, nodeService.getNode(nodeId));
    }

    @PostMapping("/{id}/stop")
    public ApiResponse<NodeInfo> stopNode(@PathVariable("id") String nodeId) throws IOException {
        nodeService.stopNode(nodeId);
        return ApiResponse.ok("Arrêt réel du processus exécuté pour " + nodeId, nodeService.getNode(nodeId));
    }

    @PostMapping("/{id}/restart")
    public ApiResponse<NodeInfo> restartNode(@PathVariable("id") String nodeId) throws IOException {
        nodeService.restartNode(nodeId);
        return ApiResponse.ok("Redémarrage lancé pour " + nodeId, nodeService.getNode(nodeId));
    }

    @PostMapping("/{id}/restore")
    public ApiResponse<NodeInfo> restoreNode(@PathVariable("id") String nodeId) throws IOException {
        nodeService.restoreNode(nodeId);
        return ApiResponse.ok("Restauration lancée pour " + nodeId, nodeService.getNode(nodeId));
    }

    @PostMapping("/{id}/network-loss")
    public ApiResponse<NodeInfo> simulateNetworkLoss(@PathVariable("id") String nodeId) throws IOException {
        nodeService.simulateNetworkLoss(nodeId);
        return ApiResponse.ok("Perte réseau simulée activée sur " + nodeId, nodeService.getNode(nodeId));
    }
}
