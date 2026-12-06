package chaoslab.ai;

import chaoslab.util.ChaosConfig;

/**
 * Configuration de l'API d'intelligence artificielle externe.
 * Aucune clé API n'est codée en dur ; tout secret est lu depuis l'environnement.
 */
public record AIProviderConfig(
        String endpoint,
        String model,
        String apiKey,
        long timeoutMs,
        int maxRetries
) {
    public static AIProviderConfig fromEnv() {
        return new AIProviderConfig(
                ChaosConfig.env("CHAOSLAB_AI_ENDPOINT", "https://api.openai.com/v1/chat/completions"),
                ChaosConfig.env("CHAOSLAB_AI_MODEL", "gpt-4o-mini"),
                ChaosConfig.env("CHAOSLAB_AI_API_KEY", ""),
                ChaosConfig.envLong("CHAOSLAB_AI_TIMEOUT_MS", 15_000L),
                ChaosConfig.envInt("CHAOSLAB_AI_MAX_RETRIES", 2)
        );
    }

    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }
}
