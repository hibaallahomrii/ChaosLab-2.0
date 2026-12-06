package chaoslab.soa;

import chaoslab.model.ChaosEvent;
import chaoslab.model.NodeInfo;

import java.util.List;

/**
 * Service SOA de détection déterministe des pannes (couche de référence avant complément ML).
 */
public interface FailureDetectionService {

    List<NodeInfo> getDetectedStatuses();

    List<ChaosEvent> getFailureAndRecoveryEvents(int limit);

    String getActivePolicyDescription();
}
