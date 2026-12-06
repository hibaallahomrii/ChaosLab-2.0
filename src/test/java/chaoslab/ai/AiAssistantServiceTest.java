package chaoslab.ai;

import chaoslab.coordinator.FailureDetectorService;
import chaoslab.coordinator.NodeProcessManager;
import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.ml.RiskLevel;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.persistence.IncidentRecord;
import chaoslab.simulation.SimulationManager;
import chaoslab.task.TaskManagementService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiAssistantServiceTest {

    @Test
    void demoProviderAndHumanApprovalWorkflowOperateStrictlyOnFacts() {
        FailureDetectorService detector = new FailureDetectorService(new FailureDetectorConfig(), null);
        NodeProcessManager processManager = new NodeProcessManager();
        SimulationManager simManager = new SimulationManager(processManager, detector, null);
        TaskManagementService taskService = new TaskManagementService(detector, processManager, null, null);
        AIRecommendationService recService = new AIRecommendationService(detector, simManager, taskService, null, null);

        long now = System.currentTimeMillis();
        ClusterContext sampleContext = new ClusterContext(
                now,
                true,
                new FailureDetectorConfig(),
                80.0,
                1400.0,
                2500.0,
                List.of(
                        new NodeInfo("Node-1", NodeState.ACTIVE, now, 10L, -1L, false, true, 1001L, 10L, "127.0.0.1", 0, 100.0),
                        new NodeInfo("Node-3", NodeState.FAILED, now - 4000L, 5L, 2100L, true, true, 1003L, 5L, "127.0.0.1", 1, 60.0)
                ),
                List.of(new AnomalyDetectionResult("Node-3", now, 0.74, "ANOMALY", List.of("Pertes UDP"), "iforest-v1", "Réel")),
                List.of(new NodeRiskAssessment("Node-3", RiskLevel.CRITICAL, 85.0, 0.74, "TRAINED", List.of("État FAILED"), now)),
                List.of(new IncidentRecord(1L, now - 2000L, "Node-3", "NODE_FAILED", "Node-3 timeout", 2100L, -1L, "COORDINATOR")),
                List.of()
        );

        String promptText = ClusterContextBuilder.toFactualPromptContext(sampleContext);
        assertTrue(promptText.contains("Node-3: state=FAILED"));
        assertTrue(promptText.contains("MTTD : 1400 ms"));

        AIProviderConfig noKeyConfig = new AIProviderConfig(
                "https://api.openai.com/v1/chat/completions",
                "gpt-4o-mini",
                "",
                5000L,
                2
        );
        ChaosLabAIAssistant assistant = new ChaosLabAIAssistant(
                noKeyConfig, new ObjectMapper(), recService, () -> sampleContext);
        assertFalse(assistant.getStatus().externalApiConfigured());

        ChaosLabAIAssistant.ChatTurn turn = assistant.ask("Quel nœud est le plus risqué ?");
        assertTrue(turn.assistantMessage().content().contains("Node-3"));
        assertFalse(turn.recommendations().isEmpty());

        // Vérifier que les recommandations restent PENDING jusqu'à validation explicite
        AIRecommendation pending = turn.recommendations().get(0);
        assertEquals(AIRecommendation.Status.PENDING, pending.status());

        AIRecommendation rejected = recService.rejectRecommendation(pending.id());
        assertEquals(AIRecommendation.Status.REJECTED, rejected.status());

        // Générer une recommandation RUN_DIAGNOSTIC et l'approuver explicitement
        ClusterContext diagnosticContext = new ClusterContext(
                now,
                true,
                new FailureDetectorConfig(),
                95.0,
                1000.0,
                1500.0,
                List.of(new NodeInfo("Node-2", NodeState.ACTIVE, now, 12L, -1L, false, true, 1002L, 12L, "127.0.0.1", 1, 95.0)),
                List.of(new AnomalyDetectionResult("Node-2", now, 0.81, "ANOMALY", List.of("Latence élevée"), "iforest-v1", "Réel")),
                List.of(new NodeRiskAssessment("Node-2", RiskLevel.HIGH, 68.0, 0.81, "TRAINED", List.of("Score IF"), now)),
                List.of(),
                List.of()
        );
        List<AIRecommendation> diagRecs = recService.evaluateAndRefresh(diagnosticContext);
        AIRecommendation runDiag = diagRecs.stream()
                .filter(r -> r.actionType() == AIRecommendation.ActionType.RUN_DIAGNOSTIC && r.status() == AIRecommendation.Status.PENDING)
                .findFirst()
                .orElseThrow();
        AIRecommendation executed = recService.acceptRecommendation(runDiag.id());
        assertEquals(AIRecommendation.Status.EXECUTED, executed.status());

        detector.close();
        taskService.close();
    }
}
