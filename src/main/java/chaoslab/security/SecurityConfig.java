package chaoslab.security;

import chaoslab.util.ChaosConfig;

/**
 * Configuration centralisée de sécurité pour ChaosLab 2.0 :
 * - TLS/SSL pour Java RMI, ActiveMQ JMS et canal de contrôle TCP
 * - Authentification HMAC-SHA256 et fenêtre anti-rejeu pour les datagrammes UDP
 *
 * <p>Aucun secret ni mot de passe n'est codé en dur ni exposé dans les journaux ou APIs.
 */
public final class SecurityConfig {

    private static final long DEFAULT_ANTI_REPLAY_WINDOW_MS = 30_000L;

    private SecurityConfig() {
    }

    public static boolean isTlsEnabled() {
        return ChaosConfig.envBool("CHAOSLAB_TLS_ENABLED", false);
    }

    public static boolean isNeedClientAuth() {
        return ChaosConfig.envBool("CHAOSLAB_TLS_CLIENT_AUTH", false);
    }

    public static String getKeyStorePath() {
        return ChaosConfig.env("CHAOSLAB_KEYSTORE_PATH", "");
    }

    public static String getKeyStorePassword() {
        return ChaosConfig.env("CHAOSLAB_KEYSTORE_PASSWORD", "");
    }

    public static String getKeyStoreType() {
        return ChaosConfig.env("CHAOSLAB_KEYSTORE_TYPE", "PKCS12");
    }

    public static String getTrustStorePath() {
        return ChaosConfig.env("CHAOSLAB_TRUSTSTORE_PATH", "");
    }

    public static String getTrustStorePassword() {
        return ChaosConfig.env("CHAOSLAB_TRUSTSTORE_PASSWORD", "");
    }

    public static String getTrustStoreType() {
        return ChaosConfig.env("CHAOSLAB_TRUSTSTORE_TYPE", "PKCS12");
    }

    public static boolean isHmacEnabled() {
        return ChaosConfig.envBool("CHAOSLAB_HMAC_ENABLED", false);
    }

    public static String getHmacSecret() {
        return ChaosConfig.env("CHAOSLAB_HMAC_SECRET", "");
    }

    public static long getAntiReplayWindowMs() {
        return ChaosConfig.envLong("CHAOSLAB_ANTI_REPLAY_WINDOW_MS", DEFAULT_ANTI_REPLAY_WINDOW_MS);
    }

    public static String getJmsUsername() {
        return ChaosConfig.env("CHAOSLAB_JMS_USER", "");
    }

    public static String getJmsPassword() {
        return ChaosConfig.env("CHAOSLAB_JMS_PASSWORD", "");
    }

    public static SecurityStatusSummary getPublicStatusSummary() {
        boolean tls = isTlsEnabled();
        boolean hmac = isHmacEnabled();
        boolean hasHmacSecret = !getHmacSecret().isBlank();
        boolean hasKeystore = !getKeyStorePath().isBlank();
        boolean hasTruststore = !getTrustStorePath().isBlank();
        boolean jmsAuth = !getJmsUsername().isBlank();
        return new SecurityStatusSummary(
                tls,
                tls && hasKeystore,
                tls && hasTruststore,
                isNeedClientAuth(),
                hmac,
                hasHmacSecret,
                getAntiReplayWindowMs(),
                jmsAuth,
                "UDP classique non chiffré par TLS : protégé par HMAC-SHA256 + horodatage + fenêtre anti-rejeu lorsque activé."
        );
    }

    public record SecurityStatusSummary(
            boolean tlsEnabled,
            boolean keystoreConfigured,
            boolean truststoreConfigured,
            boolean mutualTlsRequired,
            boolean udpHmacEnabled,
            boolean hmacSecretConfigured,
            long antiReplayWindowMs,
            boolean jmsCredentialsConfigured,
            String udpSecurityNote
    ) implements java.io.Serializable {
    }
}
