package chaoslab.rmi;

import chaoslab.ai.AIRecommendation;
import chaoslab.ai.ChaosLabAIAssistant;
import chaoslab.api.dto.ClusterAnalyticsDto;
import chaoslab.api.dto.NodeAnalyticsDto;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.IsolationForestDetector;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.model.ChaosEvent;
import chaoslab.model.CoordinatorSnapshot;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeInfo;
import chaoslab.monitoring.NodeMetricSample;
import chaoslab.persistence.IncidentRecord;
import chaoslab.security.RmiSslSocketFactoryProvider;
import chaoslab.security.SecurityConfig;
import chaoslab.simulation.ChaosExperimentConfig;
import chaoslab.simulation.ChaosExperimentRun;
import chaoslab.soa.impl.DefaultAnalyticsService;
import chaoslab.task.DistributedTask;
import chaoslab.task.TaskManagementService;
import chaoslab.task.TaskType;

import java.io.IOException;
import java.rmi.RemoteException;
import java.rmi.server.RMIClientSocketFactory;
import java.rmi.server.RMIServerSocketFactory;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;

/**
 * Implémentation distante RMI du service de contrôle du coordinateur ChaosLab 2.0.
 */
public class CoordinatorServiceImpl extends UnicastRemoteObject implements CoordinatorService {

    private static final long serialVersionUID = 2L;

    private final transient CoordinatorEngine engine;
    private final transient DefaultAnalyticsService analyticsService;

    public CoordinatorServiceImpl(CoordinatorEngine engine) throws RemoteException {
        super();
        this.engine = engine;
        this.analyticsService = new DefaultAnalyticsService(engine);
    }

    public CoordinatorServiceImpl(
            CoordinatorEngine engine,
            RMIClientSocketFactory csf,
            RMIServerSocketFactory ssf) throws RemoteException {
        super(0, csf, ssf);
        this.engine = engine;
        this.analyticsService = new DefaultAnalyticsService(engine);
    }

    public static CoordinatorServiceImpl create(CoordinatorEngine engine) throws RemoteException {
        if (SecurityConfig.isTlsEnabled()) {
            try {
                RmiSslSocketFactoryProvider.SslFactories ssl = RmiSslSocketFactoryProvider.createFromEnvIfEnabled();
                if (ssl != null) {
                    return new CoordinatorServiceImpl(engine, ssl.clientSocketFactory(), ssl.serverSocketFactory());
                }
            } catch (Exception e) {
                throw new RemoteException("Impossible d'exporter le service RMI sur TLS : " + e.getMessage(), e);
            }
        }
        return new CoordinatorServiceImpl(engine);
    }

    @Override
    public void startSimulation() throws RemoteException {
        try {
            engine.startSimulation();
        } catch (IOException e) {
            throw new RemoteException("Impossible de démarrer la simulation : " + e.getMessage(), e);
        }
    }

    @Override
    public void stopSimulation() throws RemoteException {
        engine.stopSimulation();
    }

    @Override
    public void stopNode(String nodeId) throws RemoteException {
        try {
            engine.stopNode(nodeId);
        } catch (IOException | IllegalArgumentException e) {
            throw new RemoteException("Impossible d'arrêter " + nodeId + " : " + e.getMessage(), e);
        }
    }

    @Override
    public void restartNode(String nodeId) throws RemoteException {
        try {
            engine.restartNode(nodeId);
        } catch (IOException | IllegalArgumentException e) {
            throw new RemoteException("Impossible de restaurer " + nodeId + " : " + e.getMessage(), e);
        }
    }

    @Override
    public void simulateNetworkFailure(String nodeId) throws RemoteException {
        try {
            engine.simulateNetworkFailure(nodeId);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            throw new RemoteException("Impossible de simuler la perte réseau sur " + nodeId + " : " + e.getMessage(), e);
        }
    }

    @Override
    public List<NodeInfo> getNodeStatuses() throws RemoteException {
        return engine.getNodeStatuses();
    }

    @Override
    public List<ChaosEvent> getRecentEvents() throws RemoteException {
        return engine.getRecentEvents();
    }

    @Override
    public CoordinatorSnapshot getSnapshot() throws RemoteException {
        return engine.getSnapshot();
    }

    @Override
    public void updateDetectorConfig(FailureDetectorConfig config) throws RemoteException {
        try {
            engine.updateDetectorConfig(config);
        } catch (IllegalArgumentException e) {
            throw new RemoteException("Configuration invalide : " + e.getMessage(), e);
        }
    }

    @Override
    public FailureDetectorConfig getDetectorConfig() throws RemoteException {
        return engine.getDetectorConfig();
    }

    @Override
    public boolean ping() throws RemoteException {
        return true;
    }

    // --- ChaosLab 2.0 ---

    @Override
    public ClusterAnalyticsDto getClusterAnalytics() throws RemoteException {
        return analyticsService.getClusterAnalytics();
    }

    @Override
    public List<NodeAnalyticsDto> getNodesAnalytics() throws RemoteException {
        return analyticsService.getNodesAnalytics();
    }

    @Override
    public List<NodeMetricSample> getMonitoringSamples(String nodeId, int limit) throws RemoteException {
        if (nodeId == null || nodeId.isBlank()) {
            return engine.getMonitoringHistoryService().getAllRecentSamples(limit);
        }
        return engine.getMonitoringHistoryService().getSamplesForNode(nodeId, limit);
    }

    @Override
    public List<IncidentRecord> getRecentIncidents(int limit) throws RemoteException {
        return engine.getMonitoringHistoryService().getRecentIncidents(limit);
    }

    @Override
    public List<AnomalyDetectionResult> getAnomalyResults() throws RemoteException {
        return engine.getRiskAssessmentEngine().getLatestAnomalies();
    }

    @Override
    public List<NodeRiskAssessment> getRiskAssessments() throws RemoteException {
        return engine.getRiskAssessmentEngine().getLatestRisks();
    }

    @Override
    public IsolationForestDetector.ModelStatus getMlStatus() throws RemoteException {
        return engine.getRiskAssessmentEngine().getDetector().getStatus();
    }

    @Override
    public IsolationForestDetector.ModelStatus trainMlModel(boolean syntheticDemo) throws RemoteException {
        IsolationForestDetector detector = engine.getRiskAssessmentEngine().getDetector();
        return syntheticDemo ? detector.trainWithSyntheticDemoDataset() : detector.trainOnRealObservations();
    }

    @Override
    public IsolationForestDetector.ModelEvaluationReport evaluateMlModel() throws RemoteException {
        return engine.getRiskAssessmentEngine().getDetector().evaluateOnSyntheticBenchmark();
    }

    @Override
    public DistributedTask submitTask(
            String name,
            TaskType taskType,
            String preferredNodeId,
            int workloadSteps,
            String dedupKey) throws RemoteException {
        try {
            return engine.getTaskManagementService().submitTask(name, taskType, preferredNodeId, workloadSteps, dedupKey);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new RemoteException(e.getMessage(), e);
        }
    }

    @Override
    public List<DistributedTask> submitDemoTaskBatch() throws RemoteException {
        try {
            return engine.getTaskManagementService().submitDemoBatch();
        } catch (IllegalStateException e) {
            throw new RemoteException(e.getMessage(), e);
        }
    }

    @Override
    public boolean cancelTask(String taskId) throws RemoteException {
        return engine.getTaskManagementService().cancelTask(taskId);
    }

    @Override
    public List<DistributedTask> getAllTasks() throws RemoteException {
        return engine.getTaskManagementService().getAllTasks();
    }

    @Override
    public TaskManagementService.TaskSummary getTaskSummary() throws RemoteException {
        return engine.getTaskManagementService().getSummary();
    }

    @Override
    public ChaosLabAIAssistant.AssistantStatus getAiStatus() throws RemoteException {
        return engine.getAiAssistant().getStatus();
    }

    @Override
    public ChaosLabAIAssistant.ChatTurn askAiAssistant(String question) throws RemoteException {
        try {
            return engine.getAiAssistant().ask(question);
        } catch (IllegalArgumentException e) {
            throw new RemoteException(e.getMessage(), e);
        }
    }

    @Override
    public List<ChaosLabAIAssistant.ChatMessage> getAiHistory() throws RemoteException {
        return engine.getAiAssistant().getConversationHistory();
    }

    @Override
    public List<AIRecommendation> getAiRecommendations(boolean refresh) throws RemoteException {
        if (refresh) {
            return engine.getAiRecommendationService().evaluateAndRefresh(engine.buildClusterContext());
        }
        return engine.getAiRecommendationService().getRecommendations();
    }

    @Override
    public AIRecommendation acceptAiRecommendation(String recommendationId) throws RemoteException {
        try {
            return engine.getAiRecommendationService().acceptRecommendation(recommendationId);
        } catch (IllegalArgumentException e) {
            throw new RemoteException(e.getMessage(), e);
        }
    }

    @Override
    public AIRecommendation rejectAiRecommendation(String recommendationId) throws RemoteException {
        try {
            return engine.getAiRecommendationService().rejectRecommendation(recommendationId);
        } catch (IllegalArgumentException e) {
            throw new RemoteException(e.getMessage(), e);
        }
    }

    @Override
    public ChaosExperimentRun startChaosExperiment(ChaosExperimentConfig config) throws RemoteException {
        try {
            return engine.getChaosExperimentEngine().startExperiment(config);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new RemoteException(e.getMessage(), e);
        }
    }

    @Override
    public int emergencyStopChaos() throws RemoteException {
        return engine.getChaosExperimentEngine().emergencyStopAll();
    }

    @Override
    public List<ChaosExperimentRun> getChaosExperimentHistory() throws RemoteException {
        return engine.getChaosExperimentEngine().getHistory();
    }

    @Override
    public SecurityConfig.SecurityStatusSummary getSecuritySummary() throws RemoteException {
        return SecurityConfig.getPublicStatusSummary();
    }
}
