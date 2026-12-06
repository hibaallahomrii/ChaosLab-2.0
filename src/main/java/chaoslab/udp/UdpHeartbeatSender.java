package chaoslab.udp;

import chaoslab.model.HeartbeatMessage;
import chaoslab.security.HmacSigner;
import chaoslab.security.SecurityConfig;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.UnknownHostException;

/**
 * Émetteur UDP réel utilisé par chaque processus nœud pour envoyer ses heartbeats au coordinateur.
 * Supporte la signature HMAC-SHA256 optionnelle lorsque {@link SecurityConfig#isHmacEnabled()} est actif.
 */
public final class UdpHeartbeatSender implements AutoCloseable {

    private final InetAddress targetAddress;
    private final int targetPort;
    private final DatagramSocket socket;
    private final boolean hmacEnabled;
    private final String hmacSecret;

    public UdpHeartbeatSender(String coordinatorHost, int coordinatorPort)
            throws UnknownHostException, SocketException {
        this(coordinatorHost, coordinatorPort, SecurityConfig.isHmacEnabled(), SecurityConfig.getHmacSecret());
    }

    public UdpHeartbeatSender(String coordinatorHost, int coordinatorPort, boolean hmacEnabled, String hmacSecret)
            throws UnknownHostException, SocketException {
        this.targetAddress = InetAddress.getByName(coordinatorHost);
        this.targetPort = coordinatorPort;
        this.socket = new DatagramSocket();
        this.hmacEnabled = hmacEnabled && hmacSecret != null && !hmacSecret.isBlank();
        this.hmacSecret = hmacSecret == null ? "" : hmacSecret;
    }

    public synchronized void send(HeartbeatMessage message) throws IOException {
        if (socket.isClosed() || message == null) {
            return;
        }
        HeartbeatMessage outbound = hmacEnabled ? HmacSigner.signHeartbeat(message, hmacSecret) : message;
        byte[] payload = HeartbeatCodec.encode(outbound);
        DatagramPacket packet = new DatagramPacket(payload, payload.length, targetAddress, targetPort);
        socket.send(packet);
    }

    @Override
    public synchronized void close() {
        if (!socket.isClosed()) {
            socket.close();
        }
    }
}
