package chaoslab.security;

import chaoslab.model.HeartbeatMessage;
import chaoslab.udp.HeartbeatCodec;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * Authentification et vérification d'intégrité des heartbeats UDP par HMAC-SHA256
 * avec protection anti-rejeu temporelle.
 *
 * <p>Note protocolaire : UDP sans DTLS ne chiffre pas les paquets ; HMAC-SHA256 garantit
 * l'authenticité de l'émetteur et l'intégrité du datagramme.
 */
public final class HmacSigner {

    private static final String ALGORITHM = "HmacSHA256";

    private HmacSigner() {
    }

    public static String signPayload(String payload, String secret) {
        if (payload == null || secret == null || secret.isBlank()) {
            return "";
        }
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Impossible de calculer la signature HMAC-SHA256", e);
        }
    }

    public static HeartbeatMessage signHeartbeat(HeartbeatMessage msg, String secret) {
        if (msg == null || secret == null || secret.isBlank()) {
            return msg;
        }
        String canonical = HeartbeatCodec.canonicalSignablePayload(msg);
        return msg.withHmacSignature(signPayload(canonical, secret));
    }

    public static VerificationResult verifyHeartbeat(
            HeartbeatMessage msg,
            String secret,
            long antiReplayWindowMs,
            long nowMs) {
        if (msg == null) {
            return new VerificationResult(false, "Message null");
        }
        if (secret == null || secret.isBlank()) {
            return new VerificationResult(false, "Secret HMAC non configuré");
        }
        String signature = msg.getHmacSignature();
        if (signature == null || signature.isBlank()) {
            return new VerificationResult(false, "Signature HMAC manquante sur le heartbeat UDP");
        }
        long ageMs = Math.abs(nowMs - msg.getTimestampMillis());
        if (antiReplayWindowMs > 0L && ageMs > antiReplayWindowMs) {
            return new VerificationResult(false,
                    "Horodatage hors fenêtre anti-rejeu (" + ageMs + " ms > " + antiReplayWindowMs + " ms)");
        }
        String expected = signPayload(HeartbeatCodec.canonicalSignablePayload(msg), secret);
        boolean valid = MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8)
        );
        return valid
                ? new VerificationResult(true, "Signature HMAC-SHA256 valide")
                : new VerificationResult(false, "Signature HMAC-SHA256 invalide (paquet altéré ou secret incorrect)");
    }

    public record VerificationResult(boolean valid, String reason) {
    }
}
