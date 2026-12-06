package chaoslab.task;

import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.util.ChaosConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test d'intégration temps réel (multi-JVM) vérifiant :
 * 1) Exécution d'une tâche sur Node-3
 * 2) Déduplication par clé métier
 * 3) Panne réelle de Node-3 -> réaffectation automatique vers Node-1 -> complétion sur Node-1.
 */
class TaskReassignmentIntegrationTest {

    private CoordinatorEngine engine;

    @AfterEach
    void tearDown() {
        if (engine != null) {
            engine.close();
        }
    }

    @Test
    void failedNodeTaskIsAutomaticallyReassignedToHealthyNodeWithDeduplication() throws Exception {
        engine = new CoordinatorEngine(0, ChaosConfig.JMS_BROKER_URL, false);
        engine.start();
        engine.updateDetectorConfig(new FailureDetectorConfig(250L, 550L, 1100L));

        engine.startNode("Node-1");
        engine.startNode("Node-3");
        awaitNodeState("Node-1", NodeState.ACTIVE, 5000L);
        awaitNodeState("Node-3", NodeState.ACTIVE, 5000L);

        TaskManagementService taskService = engine.getTaskManagementService();
        DistributedTask submitted = taskService.submitTask(
                "Calcul Résilient",
                TaskType.NUMERIC_COMPUTE,
                "Node-3",
                16,
                "dedup-key-resilient-1"
        );
        assertEquals("Node-3", submitted.assignedNodeId());
        assertEquals(TaskStatus.RUNNING, submitted.status());

        // Déduplication : la même clé retourne la tâche existante sans doublon
        DistributedTask duplicate = taskService.submitTask(
                "Calcul Résilient",
                TaskType.NUMERIC_COMPUTE,
                "Node-3",
                16,
                "dedup-key-resilient-1"
        );
        assertEquals(submitted.taskId(), duplicate.taskId());

        // Arrêt brutal réel de Node-3
        engine.stopNode("Node-3");
        awaitNodeState("Node-3", NodeState.FAILED, 5000L);

        // Vérifie la réaffectation automatique vers Node-1 et la complétion finale
        awaitCondition(10_000L, () -> {
            DistributedTask current = findTask(taskService.getAllTasks(), submitted.taskId());
            return current != null && current.status() == TaskStatus.COMPLETED;
        }, "La tâche réaffectée aurait dû se terminer sur Node-1");

        DistributedTask completed = findTask(taskService.getAllTasks(), submitted.taskId());
        assertEquals(TaskStatus.COMPLETED, completed.status());
        assertEquals("Node-1", completed.assignedNodeId());
        assertNotEquals(submitted.attemptId(), completed.attemptId());
        assertTrue(completed.retryCount() >= 1);
        assertTrue(completed.executionHistory().size() >= 2);
        assertTrue(taskService.getSummary().totalReassignmentsCount() >= 1);
    }

    private static DistributedTask findTask(List<DistributedTask> tasks, String taskId) {
        return tasks.stream().filter(t -> taskId.equals(t.taskId())).findFirst().orElse(null);
    }

    private void awaitNodeState(String nodeId, NodeState expected, long timeoutMs) throws InterruptedException {
        awaitCondition(timeoutMs, () -> {
            NodeInfo info = engine.getFailureDetector().getNodeStatus(nodeId);
            return info != null && info.getState() == expected;
        }, nodeId + " n'a pas atteint " + expected);
    }

    private static void awaitCondition(long timeoutMs, BooleanSupplier cond, String message) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) {
                return;
            }
            Thread.sleep(75L);
        }
        assertTrue(cond.getAsBoolean(), message);
    }
}
