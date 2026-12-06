package chaoslab.ai;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.Supplier;

/**
 * Façade principale de ChaosLab AI Assistant : sélectionne le fournisseur configuré
 * (API externe via {@code CHAOSLAB_AI_API_KEY} ou {@link DemoRuleBasedAIProvider} en mode démo),
 * conserve l'historique borné de conversation et expose les recommandations validables.
 */
public final class ChaosLabAIAssistant {

    private static final int MAX_CHAT_HISTORY = 60;

    private final AIProviderConfig config;
    private final AIProvider activeProvider;
    private final AIRecommendationService recommendationService;
    private final Supplier<ClusterContext> contextSupplier;
    private final Deque<ChatMessage> conversationHistory = new ConcurrentLinkedDeque<>();

    public ChaosLabAIAssistant(
            AIRecommendationService recommendationService,
            Supplier<ClusterContext> contextSupplier) {
        this(AIProviderConfig.fromEnv(), new ObjectMapper(), recommendationService, contextSupplier);
    }

    public ChaosLabAIAssistant(
            AIProviderConfig config,
            ObjectMapper objectMapper,
            AIRecommendationService recommendationService,
            Supplier<ClusterContext> contextSupplier) {
        this.config = config;
        this.recommendationService = recommendationService;
        this.contextSupplier = contextSupplier;
        this.activeProvider = config.hasApiKey()
                ? new HttpOpenAiCompatibleProvider(config, objectMapper)
                : new DemoRuleBasedAIProvider();
    }

    public ChatTurn ask(String question) {
        String cleanQuestion = question == null ? "" : question.trim();
        if (cleanQuestion.isEmpty()) {
            throw new IllegalArgumentException("La question ne doit pas être vide.");
        }
        long now = System.currentTimeMillis();
        ClusterContext context = contextSupplier.get();
        recommendationService.evaluateAndRefresh(context);

        String answer = activeProvider.ask(cleanQuestion, context);
        ChatMessage userMsg = new ChatMessage("USER", cleanQuestion, now, activeProvider.getProviderName());
        ChatMessage aiMsg = new ChatMessage("ASSISTANT", answer, System.currentTimeMillis(), activeProvider.getProviderName());
        appendHistory(userMsg);
        appendHistory(aiMsg);
        return new ChatTurn(userMsg, aiMsg, recommendationService.getRecommendations());
    }

    private void appendHistory(ChatMessage msg) {
        conversationHistory.addLast(msg);
        while (conversationHistory.size() > MAX_CHAT_HISTORY) {
            conversationHistory.pollFirst();
        }
    }

    public List<ChatMessage> getConversationHistory() {
        return new ArrayList<>(conversationHistory);
    }

    public AssistantStatus getStatus() {
        return new AssistantStatus(
                activeProvider.getProviderName(),
                activeProvider.isExternalConfigured(),
                config.endpoint(),
                config.model(),
                activeProvider.isExternalConfigured()
                        ? "Connecté à l'API IA externe configurée via CHAOSLAB_AI_API_KEY"
                        : "Mode Démonstration Local (aucune clé CHAOSLAB_AI_API_KEY définie)"
        );
    }

    public AIRecommendationService getRecommendationService() {
        return recommendationService;
    }

    public record ChatMessage(
            String role,
            String content,
            long timestampMs,
            String provider
    ) implements Serializable {
    }

    public record ChatTurn(
            ChatMessage userMessage,
            ChatMessage assistantMessage,
            List<AIRecommendation> recommendations
    ) implements Serializable {
    }

    public record AssistantStatus(
            String providerName,
            boolean externalApiConfigured,
            String configuredEndpoint,
            String configuredModel,
            String modeDescription
    ) implements Serializable {
    }
}
