package chaoslab.api;

import chaoslab.api.dto.ApiResponse;
import chaoslab.api.dto.ClusterAnalyticsDto;
import chaoslab.api.dto.NodeAnalyticsDto;
import chaoslab.soa.AnalyticsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Contrôleur REST SOA pour les statistiques et indicateurs analytiques du cluster.
 */
@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/summary")
    public ApiResponse<ClusterAnalyticsDto> getClusterSummary() {
        return ApiResponse.ok("Résumé analytique du cluster", analyticsService.getClusterAnalytics());
    }

    @GetMapping("/nodes")
    public ApiResponse<List<NodeAnalyticsDto>> getNodesAnalytics() {
        return ApiResponse.ok("Analytique détaillée par nœud", analyticsService.getNodesAnalytics());
    }
}
