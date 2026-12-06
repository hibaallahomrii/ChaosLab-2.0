package chaoslab.coordinator;

import chaoslab.model.ChaosEvent;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.HeartbeatMessage;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FailureDetectorServiceTest {

    @Test
    void transitionsActiveSuspectFailedAndRecovered() throws InterruptedException {
        List<ChaosEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch startedLatch = new CountDownLatch(1);
        CountDownLatch suspectLatch = new CountDownLatch(1);
        CountDownLatch failedLatch = new CountDownLatch(1);
        CountDownLatch recoveringLatch = new CountDownLatch(1);
        CountDownLatch recoveredLatch = new CountDownLatch(1);

        // Fenêtre suffisamment large entre SUSPECT (450 ms) et FAILED (1200 ms) pour éviter
        // toute sensibilité à la gigue d'ordonnancement OS (période de contrôle = 200 ms).
        FailureDetectorConfig config = new FailureDetectorConfig(200L, 450L, 1200L);

        try (FailureDetectorService detector = new FailureDetectorService(config, event -> {
            events.add(event);
            switch (event.getType()) {
                case NODE_STARTED -> startedLatch.countDown();
                case NODE_SUSPECT -> suspectLatch.countDown();
                case NODE_FAILED -> failedLatch.countDown();
                case NODE_RECOVERING -> recoveringLatch.countDown();
                case NODE_RECOVERED -> recoveredLatch.countDown();
                default -> { }
            }
        })) {
            detector.start();

            detector.onHeartbeat(new HeartbeatMessage("Node-3", 1L, System.currentTimeMillis(), 1111L));
            assertTrue(startedLatch.await(2, TimeUnit.SECONDS), "NODE_STARTED attendu");
            assertEquals(NodeState.ACTIVE, findNode(detector.getNodeStatuses(), "Node-3").getState());

            // Attente conditionnelle jusqu'à l'observation réelle de SUSPECT
            assertTrue(suspectLatch.await(3, TimeUnit.SECONDS), "NODE_SUSPECT attendu");
            awaitCondition(1000L,
                    () -> findNode(detector.getNodeStatuses(), "Node-3").getState() == NodeState.SUSPECT,
                    "L'état du nœud aurait dû passer à SUSPECT");

            // Attente conditionnelle jusqu'à l'observation réelle de FAILED
            assertTrue(failedLatch.await(3, TimeUnit.SECONDS), "NODE_FAILED attendu");
            awaitCondition(1000L,
                    () -> findNode(detector.getNodeStatuses(), "Node-3").getState() == NodeState.FAILED,
                    "L'état du nœud aurait dû passer à FAILED");

            NodeInfo failedInfo = findNode(detector.getNodeStatuses(), "Node-3");
            assertEquals(NodeState.FAILED, failedInfo.getState());
            assertTrue(failedInfo.getLastDetectionDurationMs() >= 1200L,
                    "Durée de détection attendue >= 1200 ms, observée : " + failedInfo.getLastDetectionDurationMs());

            // Récupération : FAILED -> RECOVERING -> ACTIVE
            detector.markNodeRecovering("Node-3");
            assertTrue(recoveringLatch.await(2, TimeUnit.SECONDS), "NODE_RECOVERING attendu");
            assertEquals(NodeState.RECOVERING, findNode(detector.getNodeStatuses(), "Node-3").getState());

            detector.onHeartbeat(new HeartbeatMessage("Node-3", 2L, System.currentTimeMillis(), 2222L));
            assertTrue(recoveredLatch.await(2, TimeUnit.SECONDS), "NODE_RECOVERED attendu");
            assertEquals(NodeState.ACTIVE, findNode(detector.getNodeStatuses(), "Node-3").getState());

            List<NodeEventType> types = events.stream().map(ChaosEvent::getType).toList();
            assertEquals(
                    List.of(
                            NodeEventType.NODE_STARTED,
                            NodeEventType.NODE_SUSPECT,
                            NodeEventType.NODE_FAILED,
                            NodeEventType.NODE_RECOVERING,
                            NodeEventType.NODE_RECOVERED
                    ),
                    types
            );
        }
    }

    private static void awaitCondition(long timeoutMs, BooleanSupplier condition, String failureMessage)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(25L);
        }
        assertTrue(condition.getAsBoolean(), failureMessage);
    }

    private static NodeInfo findNode(List<NodeInfo> nodes, String nodeId) {
        return nodes.stream()
                .filter(n -> n.getNodeId().equals(nodeId))
                .findFirst()
                .orElseThrow();
    }
}
