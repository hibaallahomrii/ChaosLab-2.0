package chaoslab.rmi;

import chaoslab.ai.AIRecommendation;
import chaoslab.ai.ChaosLabAIAssistant;
import chaoslab.api.dto.ClusterAnalyticsDto;
import chaoslab.api.dto.NodeAnalyticsDto;
import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.IsolationForestDetector;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.model.ChaosEvent;
import chaoslab.model.CoordinatorSnapshot;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeInfo;
import chaoslab.monitoring.NodeMetricSample;
import chaoslab.persistence.IncidentRecord;
import chaoslab.security.SecurityConfig;
import chaoslab.simulation.ChaosExperimentConfig;
import chaoslab.simulation.ChaosExperimentRun;
import chaoslab.task.DistributedTask;
import chaoslab.task.TaskManagementService;
import chaoslab.task.TaskType;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/**
 * Interface distante Java RMI exposée par le coordinateur ChaosLab 2.0.
 * L'interface graphique JavaFX appelle exclusivement ces méthodes distantes.
 */
public interface CoordinatorService extends Remote {

    // --- Méthodes existantes préservées ---

    void startSimulation() throws RemoteException;

    void stopSimulation() throws RemoteException;

    void stopNode(String nodeId) throws RemoteException;

    void restartNode(String nodeId) throws RemoteException;

    void simulateNetworkFailure(String nodeId) throws RemoteException;

    List<NodeInfo> getNodeStatuses() throws RemoteException;

    List<ChaosEvent> getRecentEvents() throws RemoteException;

    CoordinatorSnapshot getSnapshot() throws RemoteException;

    void updateDetectorConfig(FailureDetectorConfig config) throws RemoteException;

    FailureDetectorConfig getDetectorConfig() throws RemoteException;

    boolean ping() throws RemoteException;

    // --- ChaosLab 2.0 : Analytique, ML, Tâches, Assistant IA, Chaos avancé, Sécurité ---

    ClusterAnalyticsDto getClusterAnalytics() throws RemoteException;

    List<NodeAnalyticsDto> getNodesAnalytics() throws RemoteException;

    List<NodeMetricSample> getMonitoringSamples(String nodeId, int limit) throws RemoteException;

    List<IncidentRecord> getRecentIncidents(int limit) throws RemoteException;

    List<AnomalyDetectionResult> getAnomalyResults() throws RemoteException;

    List<NodeRiskAssessment> getRiskAssessments() throws RemoteException;

    IsolationForestDetector.ModelStatus getMlStatus() throws RemoteException;

    IsolationForestDetector.ModelStatus trainMlModel(boolean syntheticDemo) throws RemoteException;

    IsolationForestDetector.ModelEvaluationReport evaluateMlModel() throws RemoteException;

    DistributedTask submitTask(String name, TaskType taskType, String preferredNodeId, int workloadSteps, String dedupKey)
            throws RemoteException;

    List<DistributedTask> submitDemoTaskBatch() throws RemoteException;

    boolean cancelTask(String taskId) throws RemoteException;

    List<DistributedTask> getAllTasks() throws RemoteException;

    TaskManagementService.TaskSummary getTaskSummary() throws RemoteException;

    ChaosLabAIAssistant.AssistantStatus getAiStatus() throws RemoteException;

    ChaosLabAIAssistant.ChatTurn askAiAssistant(String question) throws RemoteException;

    List<ChaosLabAIAssistant.ChatMessage> getAiHistory() throws RemoteException;

    List<AIRecommendation> getAiRecommendations(boolean refresh) throws RemoteException;

    AIRecommendation acceptAiRecommendation(String recommendationId) throws RemoteException;

    AIRecommendation rejectAiRecommendation(String recommendationId) throws RemoteException;

    ChaosExperimentRun startChaosExperiment(ChaosExperimentConfig config) throws RemoteException;

    int emergencyStopChaos() throws RemoteException;

    List<ChaosExperimentRun> getChaosExperimentHistory() throws RemoteException;

    SecurityConfig.SecurityStatusSummary getSecuritySummary() throws RemoteException;
}
