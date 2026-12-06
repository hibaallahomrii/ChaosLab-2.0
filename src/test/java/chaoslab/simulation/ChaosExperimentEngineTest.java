package chaoslab.simulation;

import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.util.ChaosConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChaosExperimentEngineTest {

    private CoordinatorEngine engine;

    @AfterEach
    void cleanup() {
        if (engine != null) {
            engine.close();
        }
    }

    @Test
    void scheduledDelayAndEmergencyStopCleanlyRestoreNode() throws Exception {
        engine = new CoordinatorEngine(0, ChaosConfig.JMS_BROKER_URL, false);
        engine.start();
        engine.startNode("Node-2");

        awaitCondition(5000L, () -> {
            NodeInfo n = engine.getFailureDetector().getNodeStatus("Node-2");
            return n != null && n.getState() == NodeState.ACTIVE;
        }, "Node-2 doit passer ACTIVE");

        ChaosExperimentConfig delayCfg = new ChaosExperimentConfig(
                ChaosExperimentType.NETWORK_DELAY,
                "Node-2",
                0L,
                10_000L,
                400L,
                0,
                1,
                "PARTITION-B",
                true
        );
        ChaosExperimentRun run = engine.getChaosExperimentEngine().startExperiment(delayCfg);

        awaitCondition(3000L, () -> {
            NodeInfo n = engine.getFailureDetector().getNodeStatus("Node-2");
            return n != null && n.getSimulatedDelayMs() == 400L;
        }, "Le délai réseau 400 ms doit être appliqué sur Node-2");

        int stopped = engine.getChaosExperimentEngine().emergencyStopAll();
        assertTrue(stopped >= 1);

        NodeInfo afterStop = engine.getFailureDetector().getNodeStatus("Node-2");
        assertEquals(0L, afterStop.getSimulatedDelayMs());
        assertFalse(afterStop.isNetworkPartitioned());
        assertFalse(engine.getChaosExperimentEngine().getHistory().isEmpty());
        assertEquals(run.experimentId(), engine.getChaosExperimentEngine().getHistory().get(0).experimentId());
    }

    private static void awaitCondition(long timeoutMs, BooleanSupplier cond, String message) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) {
                return;
            }
            Thread.sleep(60L);
        }
        assertTrue(cond.getAsBoolean(), message);
    }
}
