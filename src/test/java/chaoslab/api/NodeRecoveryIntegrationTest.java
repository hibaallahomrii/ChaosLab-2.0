package chaoslab.api;

import chaoslab.api.dto.DetectorConfigRequest;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.util.ChaosConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test d'intégration multi-processus vérifiant le cycle complet :
 * ACTIVE -> arrêt réel Node-3 -> SUSPECT -> FAILED -> redémarrage individuel -> RECOVERING -> ACTIVE,
 * sans perturber les autres nœuds actifs.
 */
@SpringBootTest(
        classes = {ChaosLabRestApplication.class, NodeRecoveryIntegrationTest.TestConfig.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"chaoslab.standalone.engine=false"}
)
class NodeRecoveryIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private CoordinatorEngine coordinatorEngine;

    @Autowired
    private ObjectMapper objectMapper;

    @TestConfiguration
    static class TestConfig {
        @Bean(initMethod = "start", destroyMethod = "close")
        @Primary
        CoordinatorEngine testEngine() {
            return new CoordinatorEngine(0, ChaosConfig.JMS_BROKER_URL, false);
        }
    }

    @AfterEach
    void cleanupProcesses() {
        coordinatorEngine.stopSimulation();
    }

    @Test
    void failedNodeRecoversIndividuallyWithoutRestartingOtherNodes() throws Exception {
        // Configuration de seuils courts pour test rapide
        DetectorConfigRequest cfg = new DetectorConfigRequest(250L, 600L, 1200L);
        ResponseEntity<String> cfgResp = restTemplate.exchange(
                "/api/monitoring/config",
                HttpMethod.PUT,
                new HttpEntity<>(cfg),
                String.class
        );
        assertEquals(HttpStatus.OK, cfgResp.getStatusCode());

        // 1. Démarrer Node-1 et Node-3 en processus JVM indépendants
        ResponseEntity<String> startNode1 = restTemplate.postForEntity("/api/nodes/Node-1/start", null, String.class);
        assertEquals(HttpStatus.OK, startNode1.getStatusCode());
        awaitNodeState("Node-1", "ACTIVE", 5000L);
        long node1InitialPid = fetchNode("Node-1").get("pid").asLong();
        assertTrue(node1InitialPid > 0L);

        ResponseEntity<String> startNode3 = restTemplate.postForEntity("/api/nodes/Node-3/start", null, String.class);
        assertEquals(HttpStatus.OK, startNode3.getStatusCode());
        awaitNodeState("Node-3", "ACTIVE", 5000L);
        JsonNode node3Active = fetchNode("Node-3");
        long node3InitialPid = node3Active.get("pid").asLong();
        assertTrue(node3InitialPid > 0L);

        // 2. Arrêter réellement Node-3
        ResponseEntity<String> stopNode3 = restTemplate.postForEntity("/api/nodes/Node-3/stop", null, String.class);
        assertEquals(HttpStatus.OK, stopNode3.getStatusCode());

        // 3. Attendre sa détection FAILED
        awaitNodeState("Node-3", "FAILED", 5000L);
        JsonNode node3Failed = fetchNode("Node-3");
        assertEquals("FAILED", node3Failed.get("state").asText());
        assertFalse(node3Failed.get("processRunning").asBoolean());
        assertEquals(1, node3Failed.get("failureCount").asInt());

        // Vérifier que Node-1 n'a jamais été perturbé
        JsonNode node1DuringFailure = fetchNode("Node-1");
        assertEquals("ACTIVE", node1DuringFailure.get("state").asText());
        assertEquals(node1InitialPid, node1DuringFailure.get("pid").asLong());

        // 4. Redémarrer individuellement Node-3 (FAILED -> RECOVERING -> ACTIVE)
        ResponseEntity<String> restartNode3 = restTemplate.postForEntity("/api/nodes/Node-3/restart", null, String.class);
        assertEquals(HttpStatus.OK, restartNode3.getStatusCode());

        awaitNodeState("Node-3", "ACTIVE", 5000L);
        JsonNode node3Recovered = fetchNode("Node-3");
        assertEquals("ACTIVE", node3Recovered.get("state").asText());
        assertTrue(node3Recovered.get("processRunning").asBoolean());
        long node3NewPid = node3Recovered.get("pid").asLong();
        assertTrue(node3NewPid > 0L);
        assertNotEquals(node3InitialPid, node3NewPid);
        assertEquals(1, node3Recovered.get("failureCount").asInt());

        // Vérifier que Node-1 a conservé exactement le même PID et est resté ACTIVE
        JsonNode node1AfterRecovery = fetchNode("Node-1");
        assertEquals("ACTIVE", node1AfterRecovery.get("state").asText());
        assertEquals(node1InitialPid, node1AfterRecovery.get("pid").asLong());

        // 5. Vérifier l'historique complet des transitions pour Node-3
        ResponseEntity<String> failuresResp = restTemplate.getForEntity("/api/monitoring/failures?limit=50", String.class);
        assertEquals(HttpStatus.OK, failuresResp.getStatusCode());
        JsonNode events = objectMapper.readTree(failuresResp.getBody()).get("data");
        List<String> node3EventTypes = new ArrayList<>();
        for (JsonNode ev : events) {
            if ("Node-3".equals(ev.get("nodeId").asText())) {
                node3EventTypes.add(ev.get("type").asText());
            }
        }
        assertTrue(node3EventTypes.contains("NODE_SUSPECT"));
        assertTrue(node3EventTypes.contains("NODE_FAILED"));
        assertTrue(node3EventTypes.contains("NODE_RECOVERING"));
        assertTrue(node3EventTypes.contains("NODE_RECOVERED"));
    }

    private JsonNode fetchNode(String nodeId) throws Exception {
        ResponseEntity<String> resp = restTemplate.getForEntity("/api/nodes/" + nodeId, String.class);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        return objectMapper.readTree(resp.getBody()).get("data");
    }

    private void awaitNodeState(String nodeId, String expectedState, long timeoutMs) throws Exception {
        awaitCondition(timeoutMs, () -> {
            try {
                return expectedState.equals(fetchNode(nodeId).get("state").asText());
            } catch (Exception e) {
                return false;
            }
        }, "Le nœud " + nodeId + " n'a pas atteint l'état " + expectedState + " dans le délai imparti");
    }

    private static void awaitCondition(long timeoutMs, BooleanSupplier condition, String msg)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(75L);
        }
        assertTrue(condition.getAsBoolean(), msg);
    }
}
