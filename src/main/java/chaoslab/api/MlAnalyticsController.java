package chaoslab.api;

import chaoslab.api.dto.ApiResponse;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.IsolationForestDetector;
import chaoslab.ml.NodeRiskAssessment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Contrôleur REST SOA pour l'analyse prédictive Machine Learning (Isolation Forest Smile & évaluation des risques).
 */
@RestController
@RequestMapping("/api/ml")
public class MlAnalyticsController {

    private final CoordinatorEngine engine;

    public MlAnalyticsController(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @GetMapping("/anomalies")
    public ApiResponse<List<AnomalyDetectionResult>> getLatestAnomalies() {
        return ApiResponse.ok("Derniers scores Isolation Forest par nœud",
                engine.getRiskAssessmentEngine().getLatestAnomalies());
    }

    @GetMapping("/risks")
    public ApiResponse<List<NodeRiskAssessment>> getLatestRisks() {
        return ApiResponse.ok("Évaluation des risques par nœud",
                engine.getRiskAssessmentEngine().getLatestRisks());
    }

    @GetMapping("/history")
    public ApiResponse<List<AnomalyDetectionResult>> getAnomalyHistory(
            @RequestParam(name = "limit", defaultValue = "60") int limit) {
        return ApiResponse.ok("Historique des anomalies détectées",
                engine.getRiskAssessmentEngine().getPredictionHistory(limit));
    }

    @GetMapping("/status")
    public ApiResponse<IsolationForestDetector.ModelStatus> getModelStatus() {
        return ApiResponse.ok("État du modèle Isolation Forest",
                engine.getRiskAssessmentEngine().getDetector().getStatus());
    }

    @PostMapping("/train/real")
    public ApiResponse<IsolationForestDetector.ModelStatus> trainOnReal() {
        IsolationForestDetector.ModelStatus status =
                engine.getRiskAssessmentEngine().getDetector().trainOnRealObservations();
        return ApiResponse.ok("Entraînement sur observations réelles exécuté", status);
    }

    @PostMapping("/train/demo")
    public ApiResponse<IsolationForestDetector.ModelStatus> trainOnDemo() {
        IsolationForestDetector.ModelStatus status =
                engine.getRiskAssessmentEngine().getDetector().trainWithSyntheticDemoDataset();
        return ApiResponse.ok("Modèle entraîné sur le jeu synthétique de démonstration", status);
    }

    @GetMapping("/evaluate")
    public ApiResponse<IsolationForestDetector.ModelEvaluationReport> evaluateModel() {
        return ApiResponse.ok("Évaluation sur jeu synthétique étiqueté",
                engine.getRiskAssessmentEngine().getDetector().evaluateOnSyntheticBenchmark());
    }
}
