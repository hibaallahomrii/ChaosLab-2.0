package chaoslab.util;

/**
 * Journalisation console thread-safe et légère (sans dépendance externe pour les processus Node).
 */
public final class ChaosLogger {

    private ChaosLogger() {
    }

    public static void info(String component, String message) {
        log("INFO", component, message);
    }

    public static void warn(String component, String message) {
        log("WARN", component, message);
    }

    public static void error(String component, String message, Throwable error) {
        log("ERROR", component, message + (error != null ? " -> " + error.getMessage() : ""));
    }

    private static synchronized void log(String level, String component, String message) {
        String ts = TimeFormatter.formatTimestamp(System.currentTimeMillis());
        System.out.printf("[%s] [%-5s] [%-14s] %s%n", ts, level, component, message);
    }
}
