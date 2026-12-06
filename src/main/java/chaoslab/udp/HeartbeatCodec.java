package chaoslab.udp;

import chaoslab.model.HeartbeatMessage;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Encode et décode les datagrammes UDP heartbeat selon le format texte UTF-8 rétrocompatible :
 * - Format historique (4/5 champs) : HB|<nodeId>|<sequenceNumber>|<timestampMillis>|<pid>
 * - Format ChaosLab 2.0 (8 champs) : HB|<nodeId>|<sequenceNumber>|<timestampMillis>|<pid>|<cpuPct>|<memPct>|<hmac>
 */
public final class HeartbeatCodec {

    private static final String PREFIX = "HB";

    private HeartbeatCodec() {
    }

    /**
     * Construit la charge canonique signable par HMAC-SHA256.
     */
    public static String canonicalSignablePayload(HeartbeatMessage message) {
        return PREFIX + "|"
                + message.getNodeId() + "|"
                + message.getSequenceNumber() + "|"
                + message.getTimestampMillis() + "|"
                + message.getPid() + "|"
                + formatDouble(message.getCpuUsagePercent()) + "|"
                + formatDouble(message.getMemoryUsagePercent());
    }

    public static byte[] encode(HeartbeatMessage message) {
        boolean hasTelemetry = message.getCpuUsagePercent() >= 0.0
                || message.getMemoryUsagePercent() >= 0.0
                || (message.getHmacSignature() != null && !message.getHmacSignature().isEmpty());
        String payload;
        if (hasTelemetry) {
            payload = canonicalSignablePayload(message) + "|" + safeField(message.getHmacSignature());
        } else {
            payload = PREFIX + "|"
                    + message.getNodeId() + "|"
                    + message.getSequenceNumber() + "|"
                    + message.getTimestampMillis() + "|"
                    + message.getPid();
        }
        return payload.getBytes(StandardCharsets.UTF_8);
    }

    public static HeartbeatMessage decode(byte[] data, int length) {
        if (data == null || length <= 0) {
            throw new IllegalArgumentException("Datagramme UDP vide");
        }
        String raw = new String(data, 0, length, StandardCharsets.UTF_8).trim();
        String[] parts = raw.split("\\|", -1);
        if (parts.length < 4 || !PREFIX.equals(parts[0])) {
            throw new IllegalArgumentException("Format heartbeat invalide : " + raw);
        }
        String nodeId = parts[1].trim();
        if (nodeId.isEmpty()) {
            throw new IllegalArgumentException("Identifiant de nœud manquant dans le heartbeat");
        }
        long seq = Long.parseLong(parts[2].trim());
        long timestamp = Long.parseLong(parts[3].trim());
        long pid = (parts.length >= 5 && !parts[4].trim().isEmpty()) ? Long.parseLong(parts[4].trim()) : -1L;
        if (seq < 0L) {
            throw new IllegalArgumentException("Numéro de séquence négatif : " + seq);
        }
        double cpu = parts.length >= 6 ? parseDoubleSafe(parts[5], -1.0) : -1.0;
        double mem = parts.length >= 7 ? parseDoubleSafe(parts[6], -1.0) : -1.0;
        String hmac = parts.length >= 8 ? parts[7].trim() : "";
        return new HeartbeatMessage(nodeId, seq, timestamp, pid, "", cpu, mem, hmac);
    }

    private static String formatDouble(double val) {
        if (Double.isNaN(val) || val < 0.0) {
            return "-1";
        }
        return String.format(Locale.ROOT, "%.2f", val);
    }

    private static double parseDoubleSafe(String raw, double fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String safeField(String s) {
        return s == null ? "" : s.replace('|', '_').trim();
    }
}
