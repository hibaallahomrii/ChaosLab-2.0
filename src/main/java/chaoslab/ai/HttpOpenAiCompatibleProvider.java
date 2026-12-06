package chaoslab.ai;

import chaoslab.util.ChaosLogger;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Client HTTP JDK 17 vers une API d'IA externe compatible OpenAI Chat Completions.
 * La clé API provient exclusivement de la variable d'environnement {@code CHAOSLAB_AI_API_KEY}
 * et n'est jamais journalisée.
 */
public final class HttpOpenAiCompatibleProvider implements AIProvider {

    private static final String SYSTEM_PROMPT = """
            Tu es ChaosLab AI Assistant, expert en systèmes distribués (UDP, RMI, JMS, SQLite, Isolation Forest).
            Analyse uniquement le contexte factuel fourni.
            RÈGLE STRICTE : n'invente jamais une cause de panne, une métrique ou un événement absent du contexte.
            Si les données ne permettent pas de conclure, dis-le explicitement en français clair et concis.
            """;

    private final AIProviderConfig config;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpOpenAiCompatibleProvider(AIProviderConfig config, ObjectMapper objectMapper) {
        this.config = config;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(2000L, config.timeoutMs())))
                .build();
    }

    @Override
    public String getProviderName() {
        return "API Externe (" + config.model() + ")";
    }

    @Override
    public boolean isExternalConfigured() {
        return config.hasApiKey();
    }

    @Override
    public String ask(String userQuestion, ClusterContext context) {
        if (!config.hasApiKey()) {
            throw new IllegalStateException("Clé API CHAOSLAB_AI_API_KEY absente.");
        }

        String contextText = ClusterContextBuilder.toFactualPromptContext(context);
        Map<String, Object> bodyMap = Map.of(
                "model", config.model(),
                "temperature", 0.2,
                "messages", List.of(
                        Map.of("role", "system", "content", SYSTEM_PROMPT),
                        Map.of("role", "user", "content", contextText + "\n\nQuestion utilisateur : " + userQuestion)
                )
        );

        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(bodyMap);
        } catch (IOException e) {
            throw new IllegalStateException("Erreur sérialisation requête IA : " + e.getMessage(), e);
        }

        int maxAttempts = Math.max(1, config.maxRetries() + 1);
        Exception lastError = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(config.endpoint()))
                        .timeout(Duration.ofMillis(Math.max(2000L, config.timeoutMs())))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + config.apiKey())
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                int code = response.statusCode();
                if (code >= 200 && code < 300) {
                    JsonNode root = objectMapper.readTree(response.body());
                    JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
                    if (!contentNode.isMissingNode() && !contentNode.asText().isBlank()) {
                        return "[API Externe : " + config.model() + "]\n\n" + contentNode.asText().trim();
                    }
                    return "[API Externe : " + config.model() + "] Réponse vide reçue du fournisseur.";
                }
                if (code == 401 || code == 403) {
                    return "Fournisseur IA externe indisponible : authentification refusée (HTTP " + code
                            + "). Vérifiez CHAOSLAB_AI_API_KEY.";
                }
                if (code == 429) {
                    lastError = new IOException("Quota ou limite de débit dépassé (HTTP 429)");
                } else if (code >= 500) {
                    lastError = new IOException("Erreur serveur fournisseur IA (HTTP " + code + ")");
                } else {
                    return "Fournisseur IA externe indisponible (HTTP " + code + ").";
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "Requête vers le fournisseur IA interrompue.";
            } catch (Exception e) {
                lastError = e;
            }
            if (attempt < maxAttempts) {
                ChaosLogger.warn("AI-Provider", "Nouvelle tentative vers l'API IA (" + attempt + "/" + maxAttempts + ")");
            }
        }
        String errMsg = lastError != null ? lastError.getMessage() : "Erreur réseau";
        return "Fournisseur IA externe actuellement indisponible (" + errMsg + ").";
    }
}
