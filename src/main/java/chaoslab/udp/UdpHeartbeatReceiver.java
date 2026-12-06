package chaoslab.udp;

import chaoslab.model.HeartbeatMessage;
import chaoslab.security.HmacSigner;
import chaoslab.security.SecurityConfig;
import chaoslab.util.ChaosLogger;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Récepteur UDP du coordinateur écoutant en continu les heartbeats envoyés par les nœuds.
 * Vérifie optionnellement la signature HMAC-SHA256 et la fenêtre anti-rejeu temporelle.
 */
public final class UdpHeartbeatReceiver implements AutoCloseable {

    private static final int BUFFER_SIZE = 1024;
    private static final int SOCKET_TIMEOUT_MS = 500;

    private final int port;
    private final Consumer<HeartbeatMessage> handler;
    private final boolean hmacEnabled;
    private final String hmacSecret;
    private final long antiReplayWindowMs;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong rejectedCount = new AtomicLong(0L);
    private DatagramSocket socket;
    private Thread listenerThread;

    public UdpHeartbeatReceiver(int port, Consumer<HeartbeatMessage> handler) {
        this(port, handler, SecurityConfig.isHmacEnabled(), SecurityConfig.getHmacSecret(), SecurityConfig.getAntiReplayWindowMs());
    }

    public UdpHeartbeatReceiver(
            int port,
            Consumer<HeartbeatMessage> handler,
            boolean hmacEnabled,
            String hmacSecret,
            long antiReplayWindowMs) {
        this.port = port;
        this.handler = Objects.requireNonNull(handler, "handler ne doit pas être null");
        this.hmacEnabled = hmacEnabled;
        this.hmacSecret = hmacSecret == null ? "" : hmacSecret;
        this.antiReplayWindowMs = antiReplayWindowMs;
    }

    public synchronized void start() throws SocketException {
        if (running.get()) {
            return;
        }
        this.socket = new DatagramSocket(port);
        this.socket.setSoTimeout(SOCKET_TIMEOUT_MS);
        this.running.set(true);

        this.listenerThread = new Thread(this::receiveLoop, "udp-heartbeat-receiver");
        this.listenerThread.setDaemon(true);
        this.listenerThread.start();
        ChaosLogger.info("UDP-Receiver", "Écoute UDP démarrée sur le port " + getBoundPort()
                + (hmacEnabled ? " (HMAC-SHA256 actif)" : ""));
    }

    public int getBoundPort() {
        return socket != null ? socket.getLocalPort() : port;
    }

    public long getRejectedCount() {
        return rejectedCount.get();
    }

    private void receiveLoop() {
        byte[] buffer = new byte[BUFFER_SIZE];
        while (running.get()) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                socket.receive(packet);
                HeartbeatMessage decoded = HeartbeatCodec.decode(packet.getData(), packet.getLength());
                if (hmacEnabled) {
                    HmacSigner.VerificationResult res = HmacSigner.verifyHeartbeat(
                            decoded, hmacSecret, antiReplayWindowMs, System.currentTimeMillis());
                    if (!res.valid()) {
                        rejectedCount.incrementAndGet();
                        ChaosLogger.warn("UDP-Receiver", "Heartbeat rejeté (" + decoded.getNodeId() + ") : " + res.reason());
                        continue;
                    }
                }
                String sourceIp = packet.getAddress() != null ? packet.getAddress().getHostAddress() : "";
                handler.accept(decoded.withSourceIp(sourceIp));
            } catch (SocketTimeoutException ignored) {
                // Permet de vérifier régulièrement le drapeau running
            } catch (IllegalArgumentException e) {
                ChaosLogger.warn("UDP-Receiver", "Paquet UDP ignoré : " + e.getMessage());
            } catch (IOException e) {
                if (running.get()) {
                    ChaosLogger.error("UDP-Receiver", "Erreur de réception UDP", e);
                }
            }
        }
    }

    @Override
    public synchronized void close() {
        running.set(false);
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
        if (listenerThread != null) {
            listenerThread.interrupt();
        }
        ChaosLogger.info("UDP-Receiver", "Récepteur UDP arrêté");
    }
}
