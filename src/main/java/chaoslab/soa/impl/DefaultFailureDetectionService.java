package chaoslab.soa.impl;

import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.model.ChaosEvent;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.soa.FailureDetectionService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Implémentation SOA du service de détection des pannes s'appuyant sur la politique déterministe de référence.
 */
@Service
public class DefaultFailureDetectionService implements FailureDetectionService {

    private final CoordinatorEngine engine;

    public DefaultFailureDetectionService(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @Override
    public List<NodeInfo> getDetectedStatuses() {
        return engine.getNodeStatuses();
    }

    @Override
    public List<ChaosEvent> getFailureAndRecoveryEvents(int limit) {
        List<ChaosEvent> filtered = engine.getRecentEvents().stream()
                .filter(e -> e.getType() == NodeEventType.NODE_SUSPECT
                        || e.getType() == NodeEventType.NODE_FAILED
                        || e.getType() == NodeEventType.NODE_RECOVERING
                        || e.getType() == NodeEventType.NODE_RECOVERED)
                .toList();
        if (limit <= 0 || limit >= filtered.size()) {
            return filtered;
        }
        return filtered.subList(0, limit);
    }

    @Override
    public String getActivePolicyDescription() {
        FailureDetectorConfig cfg = engine.getDetectorConfig();
        return "Politique déterministe par timeout UDP : intervalle="
                + cfg.getHeartbeatIntervalMs() + " ms, SUSPECT="
                + cfg.getSuspectThresholdMs() + " ms, FAILED="
                + cfg.getFailedThresholdMs() + " ms";
    }
}
