package chaoslab.soa.impl;

import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.model.ChaosEvent;
import chaoslab.model.CoordinatorSnapshot;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.soa.MonitoringService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Implémentation SOA du service de supervision, alimentée par les mesures réelles du coordinateur.
 */
@Service
public class DefaultMonitoringService implements MonitoringService {

    private final CoordinatorEngine engine;

    public DefaultMonitoringService(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @Override
    public CoordinatorSnapshot getClusterSnapshot() {
        return engine.getSnapshot();
    }

    @Override
    public List<ChaosEvent> getRecentEvents(int limit) {
        List<ChaosEvent> all = engine.getRecentEvents();
        if (limit <= 0 || limit >= all.size()) {
            return all;
        }
        return all.subList(0, limit);
    }

    @Override
    public FailureDetectorConfig getDetectorConfig() {
        return engine.getDetectorConfig();
    }

    @Override
    public FailureDetectorConfig updateDetectorConfig(FailureDetectorConfig config) {
        engine.updateDetectorConfig(config);
        return engine.getDetectorConfig();
    }
}
