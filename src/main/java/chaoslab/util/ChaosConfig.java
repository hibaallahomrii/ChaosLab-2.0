package chaoslab.util;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Configuration réseau et paramètres système centralisés pour ChaosLab 2.0.
 * Lit les variables d'environnement (utile pour Docker et sécurité) avec repli
 * sur la configuration locale Windows par défaut.
 *
 * <p>Cette classe reste 100 % JDK 17 pur afin que {@code NodeMain} fonctionne sans dépendances externes.
 */
public final class ChaosConfig {

    public static final List<String> NODE_IDS = List.of(
            "Node-1", "Node-2", "Node-3", "Node-4", "Node-5"
    );

    public static final String COORDINATOR_HOST = env("CHAOSLAB_COORDINATOR_HOST", "127.0.0.1");
    public static final String UDP_BIND_HOST = env("CHAOSLAB_UDP_BIND_HOST", "0.0.0.0");
    public static final int UDP_HEARTBEAT_PORT = envInt("CHAOSLAB_UDP_PORT", 9876);

    public static final String RMI_HOST = env("CHAOSLAB_RMI_HOST", "127.0.0.1");
    public static final int RMI_PORT = envInt("CHAOSLAB_RMI_PORT", 1099);
    public static final String RMI_SERVICE_NAME = env("CHAOSLAB_RMI_SERVICE", "ChaosLabCoordinator");

    public static final String JMS_BROKER_URL = env("CHAOSLAB_JMS_URL", "tcp://127.0.0.1:61616");
    public static final String JMS_BROKER_BIND_URL = env("CHAOSLAB_JMS_BIND_URL", JMS_BROKER_URL);
    public static final String JMS_TOPIC_NAME = env("CHAOSLAB_JMS_TOPIC", "chaoslab.events");

    public static final int REST_PORT = envInt("CHAOSLAB_REST_PORT", 8080);
    public static final String REST_BASE_URL = env("CHAOSLAB_REST_URL", "http://127.0.0.1:" + REST_PORT);

    public static final String DB_PATH = env("CHAOSLAB_DB_PATH", "data/chaoslab.db");
    public static final String MODELS_DIR = env("CHAOSLAB_MODELS_DIR", "data/models");

    /**
     * Port de contrôle TCP de base pour les processus nœuds (Node-1 = 9901 ... Node-5 = 9905).
     */
    public static final int NODE_CONTROL_BASE_PORT = envInt("CHAOSLAB_NODE_CONTROL_BASE_PORT", 9901);
    public static final String NODE_CONTROL_BIND_HOST = env("CHAOSLAB_NODE_CONTROL_BIND_HOST", "127.0.0.1");

    private ChaosConfig() {
    }

    public static String env(String key, String fallback) {
        String val = System.getenv(key);
        if (val == null || val.isBlank()) {
            val = System.getProperty(key);
        }
        return (val == null || val.isBlank()) ? fallback : val.trim();
    }

    public static int envInt(String key, int fallback) {
        String val = env(key, "");
        if (val.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static long envLong(String key, long fallback) {
        String val = env(key, "");
        if (val.isEmpty()) {
            return fallback;
        }
        try {
            return Long.parseLong(val);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static boolean envBool(String key, boolean fallback) {
        String val = env(key, "");
        if (val.isEmpty()) {
            return fallback;
        }
        return Boolean.parseBoolean(val);
    }

    public static int controlPortForNode(String nodeId) {
        int index = NODE_IDS.indexOf(nodeId);
        if (index < 0) {
            throw new IllegalArgumentException("Identifiant de nœud inconnu : " + nodeId);
        }
        return NODE_CONTROL_BASE_PORT + index;
    }

    public static String defaultControlHostForNode(String nodeId) {
        int index = NODE_IDS.indexOf(nodeId);
        if (index >= 0) {
            String specific = env("CHAOSLAB_NODE_" + (index + 1) + "_HOST", "");
            if (!specific.isEmpty()) {
                return specific;
            }
        }
        return env("CHAOSLAB_NODE_CONTROL_HOST", COORDINATOR_HOST);
    }

    public static boolean isValidNodeId(String nodeId) {
        return nodeId != null && NODE_IDS.contains(nodeId);
    }

    /**
     * Résout le chemin vers l'exécutable java du JDK courant (Windows/Linux/macOS).
     */
    public static String resolveJavaExecutable() {
        String javaHome = System.getProperty("java.home");
        if (javaHome != null && !javaHome.isBlank()) {
            Path winExe = Path.of(javaHome, "bin", "java.exe");
            if (Files.isExecutable(winExe)) {
                return winExe.toAbsolutePath().toString();
            }
            Path unixExe = Path.of(javaHome, "bin", "java");
            if (Files.isExecutable(unixExe)) {
                return unixExe.toAbsolutePath().toString();
            }
        }
        return "java";
    }

    /**
     * Résout le classpath minimal nécessaire pour lancer un processus NodeMain indépendant.
     */
    public static String resolveNodeClasspath() {
        try {
            var codeSource = ChaosConfig.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                Path selfPath = Path.of(codeSource.getLocation().toURI());
                if (Files.exists(selfPath)) {
                    return selfPath.toAbsolutePath().toString();
                }
            }
        } catch (URISyntaxException ignored) {
            // Fallback ci-dessous
        }
        Path targetClasses = Path.of("target", "classes").toAbsolutePath();
        if (Files.exists(targetClasses)) {
            return targetClasses.toString();
        }
        return System.getProperty("java.class.path");
    }
}
