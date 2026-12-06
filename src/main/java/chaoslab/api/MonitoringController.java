package chaoslab.api;

import chaoslab.api.dto.ApiResponse;
import chaoslab.api.dto.DetectorConfigRequest;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.model.ChaosEvent;
import chaoslab.model.CoordinatorSnapshot;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.monitoring.NodeMetricSample;
import chaoslab.persistence.IncidentRecord;
import chaoslab.soa.FailureDetectionService;
import chaoslab.soa.MonitoringService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Contrôleur REST SOA pour la supervision temps réel, l'historique SQLite,
 * les événements, les métriques MTTD/MTTR et la configuration des seuils.
 */
@RestController
@RequestMapping("/api/monitoring")
public class MonitoringController {

    private final MonitoringService monitoringService;
    private final FailureDetectionService failureDetectionService;
    private final CoordinatorEngine engine;

    public MonitoringController(
            MonitoringService monitoringService,
            FailureDetectionService failureDetectionService,
            CoordinatorEngine engine) {
        this.monitoringService = monitoringService;
        this.failureDetectionService = failureDetectionService;
        this.engine = engine;
    }

    @GetMapping("/snapshot")
    public ApiResponse<CoordinatorSnapshot> getSnapshot() {
        return ApiResponse.ok("Instantané du cluster", monitoringService.getClusterSnapshot());
    }

    @GetMapping("/events")
    public ApiResponse<List<ChaosEvent>> getEvents(
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        return ApiResponse.ok("Événements récents", monitoringService.getRecentEvents(limit));
    }

    @GetMapping("/failures")
    public ApiResponse<List<ChaosEvent>> getFailureEvents(
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        return ApiResponse.ok("Événements de pannes et reprises",
                failureDetectionService.getFailureAndRecoveryEvents(limit));
    }

    @GetMapping("/metrics")
    public ApiResponse<List<NodeMetricSample>> getMetricsHistory(
            @RequestParam(name = "nodeId", required = false) String nodeId,
            @RequestParam(name = "limit", defaultValue = "60") int limit) {
        List<NodeMetricSample> samples = (nodeId == null || nodeId.isBlank())
                ? engine.getMonitoringHistoryService().getAllRecentSamples(limit)
                : engine.getMonitoringHistoryService().getSamplesForNode(nodeId, limit);
        return ApiResponse.ok("Échantillons de supervision temps réel", samples);
    }

    @GetMapping("/incidents")
    public ApiResponse<List<IncidentRecord>> getIncidentsHistory(
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        return ApiResponse.ok("Historique persistant des incidents",
                engine.getMonitoringHistoryService().getRecentIncidents(limit));
    }

    @GetMapping("/mttd-mttr")
    public ApiResponse<Map<String, Double>> getMttdMttr() {
        return ApiResponse.ok("Indicateurs MTTD / MTTR calculés sur les incidents observés", Map.of(
                "mttdMs", engine.getMonitoringHistoryService().computeAverageDetectionTimeMs(),
                "mttrMs", engine.getMonitoringHistoryService().computeAverageRecoveryTimeMs()
        ));
    }

    @GetMapping("/config")
    public ApiResponse<FailureDetectorConfig> getConfig() {
        return ApiResponse.ok("Configuration actuelle du détecteur", monitoringService.getDetectorConfig());
    }

    @PutMapping("/config")
    public ApiResponse<FailureDetectorConfig> updateConfig(@RequestBody DetectorConfigRequest request) {
        FailureDetectorConfig newConfig = new FailureDetectorConfig(
                request.heartbeatIntervalMs(),
                request.suspectThresholdMs(),
                request.failedThresholdMs()
        );
        FailureDetectorConfig updated = monitoringService.updateDetectorConfig(newConfig);
        return ApiResponse.ok("Seuils du détecteur mis à jour", updated);
    }

    @GetMapping("/policy")
    public ApiResponse<String> getPolicy() {
        return ApiResponse.ok("Politique de détection active",
                failureDetectionService.getActivePolicyDescription());
    }
}
