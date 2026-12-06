package chaoslab.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Utilitaires de formatage des dates et durées pour les logs et l'interface graphique.
 */
public final class TimeFormatter {

    private static final DateTimeFormatter TIME_FORMATTER =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    private TimeFormatter() {
    }

    public static String formatTimestamp(long epochMillis) {
        if (epochMillis <= 0L) {
            return "—";
        }
        return TIME_FORMATTER.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String formatDurationMs(long durationMs) {
        if (durationMs < 0L) {
            return "—";
        }
        if (durationMs < 1000L) {
            return durationMs + " ms";
        }
        return String.format("%.2f s (%d ms)", durationMs / 1000.0, durationMs);
    }
}
