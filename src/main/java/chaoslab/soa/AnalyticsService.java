package chaoslab.soa;

import chaoslab.api.dto.ClusterAnalyticsDto;
import chaoslab.api.dto.NodeAnalyticsDto;

import java.util.List;

/**
 * Service SOA de calcul d'indicateurs analytiques à partir des données réelles collectées.
 */
public interface AnalyticsService {

    ClusterAnalyticsDto getClusterAnalytics();

    List<NodeAnalyticsDto> getNodesAnalytics();
}
