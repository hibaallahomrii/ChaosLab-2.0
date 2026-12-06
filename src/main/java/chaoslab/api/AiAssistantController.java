package chaoslab.api;

import chaoslab.ai.AIRecommendation;
import chaoslab.ai.ChaosLabAIAssistant;
import chaoslab.api.dto.ApiResponse;
import chaoslab.coordinator.CoordinatorEngine;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Contrôleur REST SOA de l'assistant IA ChaosLab 2.0 et des recommandations validables par l'utilisateur.
 */
@RestController
@RequestMapping("/api/ai")
public class AiAssistantController {

    private final CoordinatorEngine engine;

    public AiAssistantController(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @GetMapping("/status")
    public ApiResponse<ChaosLabAIAssistant.AssistantStatus> getStatus() {
        return ApiResponse.ok("Statut du fournisseur IA", engine.getAiAssistant().getStatus());
    }

    @PostMapping("/ask")
    public ApiResponse<ChaosLabAIAssistant.ChatTurn> ask(@RequestBody AskRequest request) {
        if (request == null || request.question() == null || request.question().isBlank()) {
            throw new IllegalArgumentException("Le champ 'question' est requis.");
        }
        return ApiResponse.ok("Réponse générée à partir de l'état réel du cluster",
                engine.getAiAssistant().ask(request.question()));
    }

    @GetMapping("/history")
    public ApiResponse<List<ChaosLabAIAssistant.ChatMessage>> getHistory() {
        return ApiResponse.ok("Historique de conversation IA", engine.getAiAssistant().getConversationHistory());
    }

    @GetMapping("/recommendations")
    public ApiResponse<List<AIRecommendation>> getRecommendations(
            @RequestParam(name = "refresh", defaultValue = "false") boolean refresh) {
        List<AIRecommendation> list = refresh
                ? engine.getAiRecommendationService().evaluateAndRefresh(engine.buildClusterContext())
                : engine.getAiRecommendationService().getRecommendations();
        return ApiResponse.ok("Recommandations IA en attente ou traitées", list);
    }

    @PostMapping("/recommendations/refresh")
    public ApiResponse<List<AIRecommendation>> refreshRecommendations() {
        return ApiResponse.ok("Recommandations actualisées",
                engine.getAiRecommendationService().evaluateAndRefresh(engine.buildClusterContext()));
    }

    @PostMapping("/recommendations/{id}/accept")
    public ApiResponse<AIRecommendation> acceptRecommendation(@PathVariable("id") String id) {
        return ApiResponse.ok("Recommandation approuvée et exécutée",
                engine.getAiRecommendationService().acceptRecommendation(id));
    }

    @PostMapping("/recommendations/{id}/reject")
    public ApiResponse<AIRecommendation> rejectRecommendation(@PathVariable("id") String id) {
        return ApiResponse.ok("Recommandation refusée par l'opérateur",
                engine.getAiRecommendationService().rejectRecommendation(id));
    }

    public record AskRequest(String question) {
    }
}
