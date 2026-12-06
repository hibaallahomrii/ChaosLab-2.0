package chaoslab.coordinator;

import chaoslab.ai.AIRecommendationService;
import chaoslab.ai.ChaosLabAIAssistant;
import chaoslab.ai.ClusterContext;
import chaoslab.jms.JmsBrokerManager;
import chaoslab.jms.JmsEventPublisher;
import chaoslab.ml.RiskAssessmentEngine;
import chaoslab.model.ChaosEvent;
import chaoslab.model.CoordinatorSnapshot;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeInfo;
import chaoslab.monitoring.MonitoringHistoryService;
import chaoslab.monitoring.NodeMetricSample;
import chaoslab.persistence.SqlitePersistenceManager;
import chaoslab.simulation.ChaosExperimentEngine;
import chaoslab.simulation.SimulationManager;
import chaoslab.simulation.SimulationScenario;
import chaoslab.task.TaskManagementService;
import chaoslab.udp.UdpHeartbeatReceiver;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cœur du coordinateur ChaosLab 2.0 :
 * - Reçoit les heartbeats UDP via {@link UdpHeartbeatReceiver}
 * - Pilote la détection de pannes et télémétrie via {@link FailureDetectorService}
 * - Persiste l'historique dans SQLite via {@link SqlitePersistenceManager} & {@link MonitoringHistoryService}
 * - Détecte les anomalies et évalue les risques via {@link RiskAssessmentEngine} (Smile Isolation Forest)
 * - Gère et réaffecte automatiquement les tâches via {@link TaskManagementService}
 * - Fournit l'assistant IA explicable et les recommandations via {@link ChaosLabAIAssistant}
 * - Orchestre les scénarios Chaos avancés via {@link ChaosExperimentEngine}
 * - Publie les événements temps réel via {@link JmsEventPublisher} (ActiveMQ)
 */
public final class CoordinatorEngine implements AutoCloseable {

    private static final int MAX_EVENT_HISTORY = 200;

    private final Deque<ChaosEvent> recentEvents = new ConcurrentLinkedDeque<>();
    private final AtomicBoolean simulationRunning = new AtomicBoolean(false);

    private final SqlitePersistenceManager persistenceManager;
    private final MonitoringHistoryService monitoringHistoryService;
    private final FailureDetectorService failureDetector;
    private final NodeProcessManager processManager;
    private final SimulationManager simulationManager;
    private final RiskAssessmentEngine riskAssessmentEngine;
    private final TaskManagementService taskManagementService;
    private final AIRecommendationService aiRecommendationService;
    private final ChaosLabAIAssistant aiAssistant;
    private final ChaosExperimentEngine chaosExperimentEngine;
    private final UdpHeartbeatReceiver udpReceiver;
    private final JmsBrokerManager jmsBrokerManager;
    private final JmsEventPublisher jmsPublisher;
    private final boolean jmsEnabled;

    public CoordinatorEngine() {
        this(
                ChaosConfig.UDP_HEARTBEAT_PORT,
                ChaosConfig.JMS_BROKER_BIND_URL,
                true,
                ChaosConfig.DB_PATH,
                ChaosConfig.MODELS_DIR
        );
    }

    public CoordinatorEngine(int udpPort, String jmsBrokerUrl, boolean jmsEnabled) {
        this(udpPort, jmsBrokerUrl, jmsEnabled, ":memory:", null);
    }

    public CoordinatorEngine(
            int udpPort,
            String jmsBrokerUrl,
            boolean jmsEnabled,
            String dbPath,
            String modelsDir) {
        this.jmsEnabled = jmsEnabled;

        this.persistenceManager = new SqlitePersistenceManager(dbPath);
        this.persistenceManager.init();
        this.monitoringHistoryService = new MonitoringHistoryService(persistenceManager);

        Path resolvedModelsPath = (modelsDir == null || modelsDir.isBlank()) ? null : Path.of(modelsDir);
        this.riskAssessmentEngine = new RiskAssessmentEngine(
                resolvedModelsPath, persistenceManager, this::recordAndPublishEvent);

        FailureDetectorConfig defaultConfig = new FailureDetectorConfig();
        this.failureDetector = new FailureDetectorService(defaultConfig, this::recordAndPublishEvent);
        this.udpReceiver = new UdpHeartbeatReceiver(udpPort, failureDetector::onHeartbeat);
        this.processManager = new NodeProcessManager(this.udpReceiver::getBoundPort);
        this.simulationManager = new SimulationManager(processManager, failureDetector, this::recordAndPublishEvent);
        this.taskManagementService = new TaskManagementService(
                failureDetector, processManager, persistenceManager, this::recordAndPublishEvent);
        this.aiRecommendationService = new AIRecommendationService(
                failureDetector, simulationManager, taskManagementService, persistenceManager, this::recordAndPublishEvent);
        this.aiAssistant = new ChaosLabAIAssistant(aiRecommendationService, this::buildClusterContext);
        this.chaosExperimentEngine = new ChaosExperimentEngine(
                simulationManager, persistenceManager, this::recordAndPublishEvent);

        // Câblage télémétrie -> historique + ML
        this.failureDetector.setIncidentSink(monitoringHistoryService::recordIncident);
        this.failureDetector.setSampleSink(this::onMetricSampleObserved);

        // Câblage tolérance aux pannes : réaffectation automatique des tâches lorsqu'un nœud tombe FAILED
        this.failureDetector.addFailureListener(failedNodeId -> {
            int reassigned = taskManagementService.onNodeFailed(failedNodeId);
            if (reassigned > 0) {
                ChaosLogger.info("Coordinator", reassigned + " tâche(s) réaffectée(s) suite à la panne de " + failedNodeId);
            }
            aiRecommendationService.evaluateAndRefresh(buildClusterContext());
        });

        this.jmsBrokerManager = new JmsBrokerManager(jmsBrokerUrl);
        this.jmsPublisher = new JmsEventPublisher(jmsBrokerUrl, ChaosConfig.JMS_TOPIC_NAME);
    }

    private void onMetricSampleObserved(NodeMetricSample baseSample) {
        long intervalMs = failureDetector.getConfig().getHeartbeatIntervalMs();
        riskAssessmentEngine.evaluateSample(baseSample, intervalMs);
        var anomaly = riskAssessmentEngine.getLatestAnomalies().stream()
                .filter(a -> a.nodeId().equals(baseSample.nodeId()))
                .findFirst()
                .orElse(null);
        var risk = riskAssessmentEngine.getRiskForNode(baseSample.nodeId());

        NodeMetricSample enrichedSample = new NodeMetricSample(
                baseSample.nodeId(),
                baseSample.timestampMs(),
                baseSample.heartbeatIntervalMs(),
                baseSample.latencyMs(),
                baseSample.missingHeartbeatCount(),
                baseSample.reconnectionCount(),
                baseSample.packetLossRatePercent(),
                baseSample.cpuUsagePercent(),
                baseSample.memoryUsagePercent(),
                baseSample.uptimeMs(),
                baseSample.state(),
                baseSample.failureCount(),
                anomaly != null ? anomaly.anomalyScore() : -1.0,
                risk != null ? risk.riskLevel().name() : "LOW"
        );
        monitoringHistoryService.recordSample(enrichedSample);
    }

    public void start() throws IOException {
        udpReceiver.start();
        failureDetector.start();
        taskManagementService.start();

        if (jmsEnabled) {
            boolean brokerStarted = jmsBrokerManager.start();
            if (brokerStarted) {
                jmsPublisher.connect();
            }
        }
        ChaosLogger.info("Coordinator", "Moteur ChaosLab 2.0 prêt (UDP=" + udpReceiver.getBoundPort()
                + ", JMS=" + (jmsPublisher.isActive() ? "ACTIF" : "INACTIF")
                + ", SQLite=" + (persistenceManager.isAvailable() ? persistenceManager.getDbPath() : "OFF") + ")");
    }

    public synchronized void startSimulation() throws IOException {
        simulationRunning.set(true);
        simulationManager.startAllNodes();
    }

    public synchronized void stopSimulation() {
        simulationRunning.set(false);
        chaosExperimentEngine.emergencyStopAll();
        simulationManager.stopAllNodes();
    }

    public void startNode(String nodeId) throws IOException {
        simulationManager.startSingleNode(nodeId);
    }

    public boolean isSimulationRunning() {
        return simulationRunning.get();
    }

    public boolean isJmsActive() {
        return jmsPublisher.isActive();
    }

    public int getUdpBoundPort() {
        return udpReceiver.getBoundPort();
    }

    public void stopNode(String nodeId) throws IOException {
        simulationManager.executeScenario(SimulationScenario.NODE_PROCESS_CRASH, nodeId);
    }

    public void simulateNetworkFailure(String nodeId) throws IOException {
        simulationManager.executeScenario(SimulationScenario.SIMULATED_NETWORK_LOSS, nodeId);
    }

    public void restartNode(String nodeId) throws IOException {
        simulationManager.restoreNode(nodeId);
    }

    public void updateDetectorConfig(FailureDetectorConfig config) {
        failureDetector.updateConfig(config);
        processManager.updateHeartbeatIntervalOnRunningNodes(config.getHeartbeatIntervalMs());
    }

    public FailureDetectorConfig getDetectorConfig() {
        return failureDetector.getConfig();
    }

    public List<NodeInfo> getNodeStatuses() {
        return riskAssessmentEngine.enrichNodeInfos(
                failureDetector.getNodeStatuses(),
                taskManagementService.getActiveTaskCountByNode()
        );
    }

    public List<ChaosEvent> getRecentEvents() {
        return new ArrayList<>(recentEvents);
    }

    public CoordinatorSnapshot getSnapshot() {
        return new CoordinatorSnapshot(
                simulationRunning.get(),
                jmsPublisher.isActive(),
                failureDetector.getConfig(),
                getNodeStatuses(),
                getRecentEvents(),
                System.currentTimeMillis()
        );
    }

    public ClusterContext buildClusterContext() {
        List<NodeInfo> nodes = getNodeStatuses();
        double availSum = 0.0;
        int availCount = 0;
        for (NodeInfo n : nodes) {
            if (n.getAvailabilityPercent() >= 0.0) {
                availSum += n.getAvailabilityPercent();
                availCount++;
            }
        }
        double avgAvail = availCount > 0 ? (availSum / availCount) : -1.0;
        return new ClusterContext(
                System.currentTimeMillis(),
                simulationRunning.get(),
                failureDetector.getConfig(),
                avgAvail,
                monitoringHistoryService.computeAverageDetectionTimeMs(),
                monitoringHistoryService.computeAverageRecoveryTimeMs(),
                nodes,
                riskAssessmentEngine.getLatestAnomalies(),
                riskAssessmentEngine.getLatestRisks(),
                monitoringHistoryService.getRecentIncidents(25),
                taskManagementService.getAllTasks()
        );
    }

    public FailureDetectorService getFailureDetector() {
        return failureDetector;
    }

    public MonitoringHistoryService getMonitoringHistoryService() {
        return monitoringHistoryService;
    }

    public RiskAssessmentEngine getRiskAssessmentEngine() {
        return riskAssessmentEngine;
    }

    public TaskManagementService getTaskManagementService() {
        return taskManagementService;
    }

    public AIRecommendationService getAiRecommendationService() {
        return aiRecommendationService;
    }

    public ChaosLabAIAssistant getAiAssistant() {
        return aiAssistant;
    }

    public ChaosExperimentEngine getChaosExperimentEngine() {
        return chaosExperimentEngine;
    }

    public SimulationManager getSimulationManager() {
        return simulationManager;
    }

    public SqlitePersistenceManager getPersistenceManager() {
        return persistenceManager;
    }

    private void recordAndPublishEvent(ChaosEvent event) {
        if (event == null) {
            return;
        }
        recentEvents.addFirst(event);
        while (recentEvents.size() > MAX_EVENT_HISTORY) {
            recentEvents.pollLast();
        }
        jmsPublisher.publishAsync(event);
    }

    @Override
    public void close() {
        ChaosLogger.info("Coordinator", "Arrêt du moteur du coordinateur...");
        simulationRunning.set(false);
        chaosExperimentEngine.close();
        taskManagementService.close();
        processManager.close();
        failureDetector.close();
        udpReceiver.close();
        jmsPublisher.close();
        jmsBrokerManager.close();
        persistenceManager.close();
    }
}
