package chaoslab.soa;

import chaoslab.model.ChaosEvent;
import chaoslab.model.CoordinatorSnapshot;
import chaoslab.model.FailureDetectorConfig;

import java.util.List;

/**
 * Service SOA centralisé d'accès aux mesures de surveillance, événements et configuration.
 */
public interface MonitoringService {

    CoordinatorSnapshot getClusterSnapshot();

    List<ChaosEvent> getRecentEvents(int limit);

    FailureDetectorConfig getDetectorConfig();

    FailureDetectorConfig updateDetectorConfig(FailureDetectorConfig config);
}
