package chaoslab.node;

import chaoslab.security.SecurityConfig;
import chaoslab.security.TlsContextFactory;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Canal de contrôle TCP propre à chaque processus nœud (ports 9901 à 9905).
 * Supporte le mode TCP clair ou TLS ({@link SecurityConfig#isTlsEnabled()}) ainsi que la résolution
 * dynamique des hôtes pour le déploiement multi-conteneurs Docker.
 */
public final class NodeControlChannel implements AutoCloseable {

    private static final Map<String, String> DYNAMIC_NODE_HOSTS = new ConcurrentHashMap<>();

    private final String nodeId;
    private final int port;
    private final ChaosNodeAgent agent;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket serverSocket;
    private Thread acceptThread;

    public NodeControlChannel(String nodeId, int port, ChaosNodeAgent agent) {
        this.nodeId = nodeId;
        this.port = port;
        this.agent = agent;
    }

    public static void registerNodeHost(String nodeId, String host) {
        if (nodeId != null && host != null && !host.isBlank() && !"—".equals(host)) {
            DYNAMIC_NODE_HOSTS.put(nodeId, host.trim());
        }
    }

    public static String resolveNodeHost(String nodeId) {
        String dynamic = DYNAMIC_NODE_HOSTS.get(nodeId);
        if (dynamic != null && !dynamic.isBlank()) {
            return dynamic;
        }
        return ChaosConfig.defaultControlHostForNode(nodeId);
    }

    public synchronized void start() throws IOException {
        if (running.get()) {
            return;
        }
        this.serverSocket = createServerSocket();
        this.serverSocket.setReuseAddress(true);
        this.serverSocket.bind(new InetSocketAddress(InetAddress.getByName(ChaosConfig.NODE_CONTROL_BIND_HOST), port));
        this.serverSocket.setSoTimeout(500);
        this.running.set(true);

        this.acceptThread = new Thread(this::acceptLoop, "control-" + nodeId);
        this.acceptThread.setDaemon(true);
        this.acceptThread.start();
        ChaosLogger.info(nodeId, "Canal de contrôle TCP" + (SecurityConfig.isTlsEnabled() ? "/TLS" : "")
                + " prêt sur " + ChaosConfig.NODE_CONTROL_BIND_HOST + ":" + port);
    }

    private ServerSocket createServerSocket() throws IOException {
        if (!SecurityConfig.isTlsEnabled()) {
            return new ServerSocket();
        }
        try {
            SSLContext ssl = TlsContextFactory.createFromEnv().sslContext();
            SSLServerSocket s = (SSLServerSocket) ssl.getServerSocketFactory().createServerSocket();
            s.setNeedClientAuth(SecurityConfig.isNeedClientAuth());
            return s;
        } catch (Exception e) {
            throw new IOException("Impossible d'initialiser le canal TCP TLS pour " + nodeId + " : " + e.getMessage(), e);
        }
    }

    private void acceptLoop() {
        while (running.get()) {
            try (Socket client = serverSocket.accept();
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                 PrintWriter writer = new PrintWriter(
                         client.getOutputStream(), true, StandardCharsets.UTF_8)) {
                String cmd = reader.readLine();
                if (cmd != null) {
                    String response = handleCommand(cmd.trim());
                    writer.println(response);
                }
            } catch (SocketTimeoutException ignored) {
                // Vérifie périodiquement running
            } catch (IOException e) {
                if (running.get()) {
                    ChaosLogger.warn(nodeId, "Erreur canal de contrôle : " + e.getMessage());
                }
            }
        }
    }

    private String handleCommand(String command) {
        if ("PING".equals(command)) {
            return "PONG|" + agent.getPid() + "|" + agent.isNetworkDropped()
                    + "|" + agent.getSimulatedDelayMs()
                    + "|" + agent.getSimulatedPacketLossPercent()
                    + "|" + agent.getPartitionGroup()
                    + "|" + agent.getActiveTaskCount();
        }
        if ("DROP_NETWORK".equals(command)) {
            agent.setNetworkDropped(true);
            return "OK";
        }
        if ("RESUME_NETWORK".equals(command)) {
            agent.setNetworkDropped(false);
            return "OK";
        }
        if ("CLEAR_CHAOS".equals(command)) {
            agent.clearChaos();
            return "OK";
        }
        if (command.startsWith("SET_INTERVAL ")) {
            long intervalMs = Long.parseLong(command.substring("SET_INTERVAL ".length()).trim());
            agent.updateHeartbeatInterval(intervalMs);
            return "OK";
        }
        if (command.startsWith("SET_DELAY ")) {
            long delayMs = Long.parseLong(command.substring("SET_DELAY ".length()).trim());
            agent.setSimulatedDelayMs(delayMs);
            return "OK";
        }
        if (command.startsWith("SET_LOSS ")) {
            int lossPct = Integer.parseInt(command.substring("SET_LOSS ".length()).trim());
            agent.setSimulatedPacketLossPercent(lossPct);
            return "OK";
        }
        if (command.startsWith("SET_PARTITION ")) {
            String[] parts = command.substring("SET_PARTITION ".length()).split("\\|", -1);
            String group = parts[0].trim();
            boolean block = parts.length >= 2 && Boolean.parseBoolean(parts[1].trim());
            agent.setPartition(group, block);
            return "OK";
        }
        if (command.startsWith("EXECUTE_TASK|")) {
            String[] parts = command.split("\\|", 5);
            if (parts.length < 5) {
                return "ERROR|Format EXECUTE_TASK invalide";
            }
            return agent.submitTask(parts[1], parts[2], parts[3], Integer.parseInt(parts[4].trim()));
        }
        if (command.startsWith("TASK_STATUS|")) {
            String taskId = command.substring("TASK_STATUS|".length()).trim();
            return agent.getTaskStatusString(taskId);
        }
        if (command.startsWith("CANCEL_TASK|")) {
            String taskId = command.substring("CANCEL_TASK|".length()).trim();
            agent.cancelTask(taskId);
            return "OK";
        }
        if ("SHUTDOWN".equals(command)) {
            agent.requestStop();
            return "OK";
        }
        return "ERROR|Commande inconnue: " + command;
    }

    @Override
    public synchronized void close() {
        running.set(false);
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        if (acceptThread != null) {
            acceptThread.interrupt();
        }
    }

    /**
     * Envoie une commande TCP (ou TLS si activé) au canal de contrôle d'un nœud.
     * Retourne Optional.empty() si le nœud n'est pas joignable.
     */
    public static Optional<String> sendCommand(String nodeId, String command) {
        int port = ChaosConfig.controlPortForNode(nodeId);
        String host = resolveNodeHost(nodeId);
        try (Socket socket = createClientSocket()) {
            socket.connect(new InetSocketAddress(host, port), 450);
            socket.setSoTimeout(750);
            PrintWriter writer = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer.println(command);
            String reply = reader.readLine();
            return Optional.ofNullable(reply);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static Socket createClientSocket() throws IOException {
        if (!SecurityConfig.isTlsEnabled()) {
            return new Socket();
        }
        try {
            SSLContext ssl = TlsContextFactory.createFromEnv().sslContext();
            return ssl.getSocketFactory().createSocket();
        } catch (Exception e) {
            throw new IOException("Impossible d'ouvrir une socket client TLS : " + e.getMessage(), e);
        }
    }
}
