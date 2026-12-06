package chaoslab.api;

import chaoslab.api.dto.ApiResponse;
import chaoslab.api.dto.HealthStatusDto;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.model.NodeState;
import chaoslab.util.ChaosConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint de diagnostic / santé du coordinateur SOA ChaosLab 2.0.
 */
@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final CoordinatorEngine engine;

    @Value("${local.server.port:${server.port:8080}}")
    private int restPort;

    public HealthController(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @GetMapping
    public ApiResponse<HealthStatusDto> health() {
        int active = (int) engine.getNodeStatuses().stream()
                .filter(n -> n.getState() == NodeState.ACTIVE)
                .count();
        HealthStatusDto dto = new HealthStatusDto(
                "UP",
                engine.isSimulationRunning(),
                engine.getUdpBoundPort(),
                ChaosConfig.RMI_PORT,
                engine.isJmsActive(),
                restPort,
                active,
                System.currentTimeMillis()
        );
        return ApiResponse.ok("Coordinateur SOA opérationnel", dto);
    }
}
