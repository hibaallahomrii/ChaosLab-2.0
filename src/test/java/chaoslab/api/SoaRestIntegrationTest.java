package chaoslab.api;

import chaoslab.api.dto.DetectorConfigRequest;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.model.HeartbeatMessage;
import chaoslab.udp.UdpHeartbeatSender;
import chaoslab.util.ChaosConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
        classes = {ChaosLabRestApplication.class, SoaRestIntegrationTest.TestCoordinatorConfig.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"chaoslab.standalone.engine=false"}
)
class SoaRestIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private CoordinatorEngine coordinatorEngine;

    @Autowired
    private ObjectMapper objectMapper;

    @TestConfiguration
    static class TestCoordinatorConfig {
        @Bean(initMethod = "start", destroyMethod = "close")
        @Primary
        CoordinatorEngine testCoordinatorEngine() {
            // Port UDP éphémère (0) pour éviter tout conflit si le coordinateur réel tourne déjà
            return new CoordinatorEngine(0, ChaosConfig.JMS_BROKER_URL, false);
        }
    }

    @Test
    void healthAndNodesEndpointsReturnRealClusterState() throws Exception {
        ResponseEntity<String> healthResp = restTemplate.getForEntity("/api/health", String.class);
        assertEquals(HttpStatus.OK, healthResp.getStatusCode());
        JsonNode healthJson = objectMapper.readTree(healthResp.getBody());
        assertTrue(healthJson.get("success").asBoolean());
        assertEquals("UP", healthJson.get("data").get("status").asText());
        assertTrue(healthJson.get("data").get("udpPort").asInt() > 0);

        ResponseEntity<String> nodesResp = restTemplate.getForEntity("/api/nodes", String.class);
        assertEquals(HttpStatus.OK, nodesResp.getStatusCode());
        JsonNode nodesJson = objectMapper.readTree(nodesResp.getBody());
        assertEquals(5, nodesJson.get("data").size());

        ResponseEntity<String> unknownResp = restTemplate.getForEntity("/api/nodes/Node-99", String.class);
        assertEquals(HttpStatus.NOT_FOUND, unknownResp.getStatusCode());
        JsonNode unknownJson = objectMapper.readTree(unknownResp.getBody());
        assertFalse(unknownJson.get("success").asBoolean());
    }

    @Test
    void udpHeartbeatReflectsInRestMonitoringAndAnalytics() throws Exception {
        int udpPort = coordinatorEngine.getUdpBoundPort();
        try (UdpHeartbeatSender sender = new UdpHeartbeatSender("127.0.0.1", udpPort)) {
            sender.send(new HeartbeatMessage("Node-2", 1L, System.currentTimeMillis(), 4242L));
        }
        Thread.sleep(250L);

        ResponseEntity<String> node2Resp = restTemplate.getForEntity("/api/nodes/Node-2", String.class);
        assertEquals(HttpStatus.OK, node2Resp.getStatusCode());
        JsonNode node2Data = objectMapper.readTree(node2Resp.getBody()).get("data");
        assertEquals("ACTIVE", node2Data.get("state").asText());
        assertEquals(4242L, node2Data.get("pid").asLong());
        assertTrue(node2Data.get("totalHeartbeatsReceived").asLong() >= 1L);

        ResponseEntity<String> analyticsResp = restTemplate.getForEntity("/api/analytics/summary", String.class);
        assertEquals(HttpStatus.OK, analyticsResp.getStatusCode());
        JsonNode analyticsData = objectMapper.readTree(analyticsResp.getBody()).get("data");
        assertTrue(analyticsData.get("activeNodes").asInt() >= 1);
        assertTrue(analyticsData.get("totalHeartbeatsReceived").asLong() >= 1L);

        ResponseEntity<String> snapshotResp = restTemplate.getForEntity("/api/monitoring/snapshot", String.class);
        assertEquals(HttpStatus.OK, snapshotResp.getStatusCode());
        assertTrue(objectMapper.readTree(snapshotResp.getBody()).get("success").asBoolean());
    }

    @Test
    void monitoringConfigValidationAndConflictHandling() throws IOException {
        DetectorConfigRequest validReq = new DetectorConfigRequest(800L, 2500L, 4500L);
        ResponseEntity<String> validResp = restTemplate.exchange(
                "/api/monitoring/config",
                HttpMethod.PUT,
                new HttpEntity<>(validReq),
                String.class
        );
        assertEquals(HttpStatus.OK, validResp.getStatusCode());

        // Seuil FAILED <= SUSPECT doit renvoyer 400 Bad Request
        DetectorConfigRequest invalidReq = new DetectorConfigRequest(1000L, 4000L, 3000L);
        ResponseEntity<String> invalidResp = restTemplate.exchange(
                "/api/monitoring/config",
                HttpMethod.PUT,
                new HttpEntity<>(invalidReq),
                String.class
        );
        assertEquals(HttpStatus.BAD_REQUEST, invalidResp.getStatusCode());

        // Perte réseau sur un nœud arrêté doit renvoyer 409 Conflict
        ResponseEntity<String> conflictResp = restTemplate.postForEntity(
                "/api/nodes/Node-5/network-loss",
                null,
                String.class
        );
        assertEquals(HttpStatus.CONFLICT, conflictResp.getStatusCode());
    }
}
