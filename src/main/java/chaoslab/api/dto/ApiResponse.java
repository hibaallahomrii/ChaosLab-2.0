package chaoslab.api.dto;

/**
 * Enveloppe JSON standardisée pour les réponses REST de ChaosLab 2.0.
 */
public record ApiResponse<T>(
        boolean success,
        String message,
        T data,
        long timestampMs
) {
    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, message, data, System.currentTimeMillis());
    }

    public static <T> ApiResponse<T> error(String message) {
        return new ApiResponse<>(false, message, null, System.currentTimeMillis());
    }
}
