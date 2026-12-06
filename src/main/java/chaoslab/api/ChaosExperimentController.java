package chaoslab.api;

import chaoslab.api.dto.ApiResponse;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.simulation.ChaosExperimentConfig;
import chaoslab.simulation.ChaosExperimentRun;
import chaoslab.simulation.ChaosExperimentType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/**
 * Contrôleur REST SOA pour l'orchestration d'expériences Chaos avancées et l'arrêt d'urgence.
 */
@RestController
@RequestMapping("/api/chaos")
public class ChaosExperimentController {

    private final CoordinatorEngine engine;

    public ChaosExperimentController(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @GetMapping("/types")
    public ApiResponse<List<ChaosExperimentType>> listTypes() {
        return ApiResponse.ok("Types d'expériences Chaos disponibles",
                Arrays.asList(ChaosExperimentType.values()));
    }

    @GetMapping("/history")
    public ApiResponse<List<ChaosExperimentRun>> getHistory() {
        return ApiResponse.ok("Historique des expériences Chaos",
                engine.getChaosExperimentEngine().getHistory());
    }

    @PostMapping("/start")
    public ApiResponse<ChaosExperimentRun> startExperiment(@RequestBody ChaosExperimentConfig config) {
        ChaosExperimentRun run = engine.getChaosExperimentEngine().startExperiment(config);
        return ApiResponse.ok("Expérience Chaos planifiée / démarrée", run);
    }

    @PostMapping("/emergency-stop")
    public ApiResponse<Integer> emergencyStop() {
        int stopped = engine.getChaosExperimentEngine().emergencyStopAll();
        return ApiResponse.ok("Arrêt d'urgence exécuté", stopped);
    }
}
