package chaoslab.api;

import chaoslab.coordinator.CoordinatorEngine;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
        classes = {ChaosLabRestApplication.class, ChaosLab2RestIntegrationTest.TestConfig.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"chaoslab.standalone.engine=false"}
)
class ChaosLab2RestIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @TestConfiguration
    static class TestConfig {
        @Bean(initMethod = "start", destroyMethod = "close")
        @Primary
        CoordinatorEngine testCoordinatorEngine() {
            return new CoordinatorEngine(0, ChaosConfig.JMS_BROKER_URL, false);
        }
    }

    @Test
    void mlAiTasksChaosMonitoringAndSecurityEndpointsRespondCleanly() throws Exception {
        // ML Demo training + Evaluation
        ResponseEntity<String> mlTrainResp = restTemplate.postForEntity("/api/ml/train/demo", null, String.class);
        assertEquals(HttpStatus.OK, mlTrainResp.getStatusCode());
        JsonNode mlStatus = objectMapper.readTree(mlTrainResp.getBody()).get("data");
        assertTrue(mlStatus.get("trained").asBoolean());

        ResponseEntity<String> mlEvalResp = restTemplate.getForEntity("/api/ml/evaluate", String.class);
        assertEquals(HttpStatus.OK, mlEvalResp.getStatusCode());
        assertTrue(objectMapper.readTree(mlEvalResp.getBody()).get("data").get("totalSamples").asInt() > 0);

        ResponseEntity<String> mlRisksResp = restTemplate.getForEntity("/api/ml/risks", String.class);
        assertEquals(HttpStatus.OK, mlRisksResp.getStatusCode());
        assertEquals(5, objectMapper.readTree(mlRisksResp.getBody()).get("data").size());

        // AI Assistant status + factual query
        ResponseEntity<String> aiStatusResp = restTemplate.getForEntity("/api/ai/status", String.class);
        assertEquals(HttpStatus.OK, aiStatusResp.getStatusCode());
        assertFalse(objectMapper.readTree(aiStatusResp.getBody()).get("data").get("externalApiConfigured").asBoolean());

        ResponseEntity<String> aiAskResp = restTemplate.postForEntity(
                "/api/ai/ask", Map.of("question", "Quel est l'état global du cluster ?"), String.class);
        assertEquals(HttpStatus.OK, aiAskResp.getStatusCode());
        assertTrue(objectMapper.readTree(aiAskResp.getBody()).get("success").asBoolean());

        // Tasks summary + Chaos types + Monitoring metrics/incidents + Security status
        assertEquals(HttpStatus.OK, restTemplate.getForEntity("/api/tasks/summary", String.class).getStatusCode());
        ResponseEntity<String> chaosTypes = restTemplate.getForEntity("/api/chaos/types", String.class);
        assertEquals(HttpStatus.OK, chaosTypes.getStatusCode());
        assertEquals(8, objectMapper.readTree(chaosTypes.getBody()).get("data").size());

        assertEquals(HttpStatus.OK, restTemplate.getForEntity("/api/monitoring/mttd-mttr", String.class).getStatusCode());
        assertEquals(HttpStatus.OK, restTemplate.getForEntity("/api/monitoring/incidents", String.class).getStatusCode());

        ResponseEntity<String> secResp = restTemplate.getForEntity("/api/security/status", String.class);
        assertEquals(HttpStatus.OK, secResp.getStatusCode());
        assertFalse(secResp.getBody().contains("password="), "Aucun secret ne doit être exposé");
    }
}
