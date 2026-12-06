package chaoslab.app;

import chaoslab.model.FailureDetectorConfig;
import chaoslab.node.ChaosNodeAgent;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

/**
 * Point d'entrée autonome d'un nœud distribué indépendant (Node-1 .. Node-5).
 * Exemple : java -cp target/classes chaoslab.app.NodeMain Node-1
 */
public final class NodeMain {

    private NodeMain() {
    }

    public static void main(String[] args) {
        if (args.length < 1 || !ChaosConfig.isValidNodeId(args[0])) {
            System.err.println("Usage : chaoslab.app.NodeMain <Node-1|Node-2|Node-3|Node-4|Node-5> [intervalMs] [host] [udpPort]");
            System.exit(1);
            return;
        }

        String nodeId = args[0];
        long intervalMs = args.length >= 2
                ? Long.parseLong(args[1])
                : FailureDetectorConfig.DEFAULT_HEARTBEAT_INTERVAL_MS;
        String host = args.length >= 3 ? args[2] : ChaosConfig.COORDINATOR_HOST;
        int udpPort = args.length >= 4 ? Integer.parseInt(args[3]) : ChaosConfig.UDP_HEARTBEAT_PORT;

        ChaosNodeAgent agent = new ChaosNodeAgent(nodeId, intervalMs, host, udpPort);
        Runtime.getRuntime().addShutdownHook(new Thread(agent::close, "shutdown-" + nodeId));

        try {
            agent.start();
            agent.awaitTermination();
        } catch (Exception e) {
            ChaosLogger.error(nodeId, "Erreur fatale dans le processus nœud", e);
            System.exit(2);
        } finally {
            agent.close();
        }
    }
}
