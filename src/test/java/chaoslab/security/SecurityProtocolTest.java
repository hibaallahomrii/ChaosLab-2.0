package chaoslab.security;

import chaoslab.jms.JmsBrokerManager;
import chaoslab.jms.JmsEventPublisher;
import chaoslab.jms.JmsEventSubscriber;
import chaoslab.model.ChaosEvent;
import chaoslab.model.HeartbeatMessage;
import chaoslab.model.NodeEventType;
import chaoslab.udp.UdpHeartbeatReceiver;
import chaoslab.udp.UdpHeartbeatSender;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityProtocolTest {

    @TempDir
    Path tempDir;

    @Test
    void hmacSignsVerifiesAndRejectsTamperedOrReplayedHeartbeats() throws Exception {
        String secret = "test-only-hmac-secret-key-2026";
        long now = System.currentTimeMillis();
        HeartbeatMessage raw = new HeartbeatMessage("Node-1", 42L, now, 1234L, "", 12.5, 40.0, "");
        HeartbeatMessage signed = HmacSigner.signHeartbeat(raw, secret);

        assertTrue(HmacSigner.verifyHeartbeat(signed, secret, 30_000L, now + 500L).valid());

        HeartbeatMessage wrongSecret = HmacSigner.signHeartbeat(raw, "wrong-secret");
        assertFalse(HmacSigner.verifyHeartbeat(wrongSecret, secret, 30_000L, now + 500L).valid());

        HeartbeatMessage tamperedNode = new HeartbeatMessage("Node-2", 42L, now, 1234L, "", 12.5, 40.0, signed.getHmacSignature());
        assertFalse(HmacSigner.verifyHeartbeat(tamperedNode, secret, 30_000L, now + 500L).valid());

        // Fenêtre anti-rejeu dépassée
        assertFalse(HmacSigner.verifyHeartbeat(signed, secret, 5_000L, now + 20_000L).valid());

        // Réception UDP réelle avec HMAC activé
        List<HeartbeatMessage> received = new CopyOnWriteArrayList<>();
        try (UdpHeartbeatReceiver receiver = new UdpHeartbeatReceiver(0, received::add, true, secret, 30_000L)) {
            receiver.start();
            int port = receiver.getBoundPort();

            try (UdpHeartbeatSender unsignedSender = new UdpHeartbeatSender("127.0.0.1", port, false, "");
                 UdpHeartbeatSender signedSender = new UdpHeartbeatSender("127.0.0.1", port, true, secret)) {
                unsignedSender.send(new HeartbeatMessage("Node-1", 1L, System.currentTimeMillis(), 100L));
                Thread.sleep(150L);
                assertEquals(0, received.size());
                assertTrue(receiver.getRejectedCount() >= 1);

                signedSender.send(new HeartbeatMessage("Node-1", 2L, System.currentTimeMillis(), 100L));
                long deadline = System.currentTimeMillis() + 2000L;
                while (received.isEmpty() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(50L);
                }
                assertEquals(1, received.size());
                assertEquals(2L, received.get(0).getSequenceNumber());
            }
        }
    }

    @Test
    void tlsMaterialLoadsAndSecuresActiveMqSslTransport() throws Exception {
        String keytool = resolveKeytool();
        Assumptions.assumeTrue(keytool != null, "keytool JDK introuvable");

        Path ks = tempDir.resolve("test-keystore.p12");
        Path cer = tempDir.resolve("test-cert.cer");
        Path ts = tempDir.resolve("test-truststore.p12");
        String pass = "test-store-pass";

        runCmd(keytool, "-genkeypair", "-alias", "chaos-test", "-keyalg", "RSA", "-keysize", "2048",
                "-storetype", "PKCS12", "-keystore", ks.toString(), "-storepass", pass, "-keypass", pass,
                "-validity", "10", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1");
        runCmd(keytool, "-exportcert", "-alias", "chaos-test", "-storetype", "PKCS12",
                "-keystore", ks.toString(), "-storepass", pass, "-file", cer.toString());
        runCmd(keytool, "-importcert", "-noprompt", "-alias", "chaos-test", "-storetype", "PKCS12",
                "-keystore", ts.toString(), "-storepass", pass, "-file", cer.toString());

        assertTrue(Files.exists(ks));
        assertTrue(Files.exists(ts));

        System.setProperty("CHAOSLAB_TLS_ENABLED", "true");
        System.setProperty("CHAOSLAB_KEYSTORE_PATH", ks.toString());
        System.setProperty("CHAOSLAB_KEYSTORE_PASSWORD", pass);
        System.setProperty("CHAOSLAB_TRUSTSTORE_PATH", ts.toString());
        System.setProperty("CHAOSLAB_TRUSTSTORE_PASSWORD", pass);

        try {
            int sslPort;
            try (java.net.ServerSocket ss = new java.net.ServerSocket(0)) {
                sslPort = ss.getLocalPort();
            }
            String sslUrl = "ssl://127.0.0.1:" + sslPort;
            CountDownLatch latch = new CountDownLatch(1);
            try (JmsBrokerManager broker = new JmsBrokerManager(sslUrl)) {
                assertTrue(broker.start());
                try (JmsEventSubscriber subscriber = new JmsEventSubscriber(sslUrl, "chaoslab.test.tls", ev -> latch.countDown());
                     JmsEventPublisher publisher = new JmsEventPublisher(sslUrl, "chaoslab.test.tls")) {
                    assertTrue(subscriber.connect());
                    assertTrue(publisher.connect());
                    publisher.publishAsync(new ChaosEvent(System.currentTimeMillis(), "Node-1",
                            NodeEventType.NODE_STARTED, "TLS OK", -1L, "TEST"));
                    assertTrue(latch.await(5, TimeUnit.SECONDS));
                }
            }
        } finally {
            System.clearProperty("CHAOSLAB_TLS_ENABLED");
            System.clearProperty("CHAOSLAB_KEYSTORE_PATH");
            System.clearProperty("CHAOSLAB_KEYSTORE_PASSWORD");
            System.clearProperty("CHAOSLAB_TRUSTSTORE_PATH");
            System.clearProperty("CHAOSLAB_TRUSTSTORE_PASSWORD");
        }
    }

    private static String resolveKeytool() {
        String javaHome = System.getProperty("java.home");
        if (javaHome == null) {
            return null;
        }
        Path win = Path.of(javaHome, "bin", "keytool.exe");
        if (Files.isExecutable(win)) {
            return win.toString();
        }
        Path unix = Path.of(javaHome, "bin", "keytool");
        return Files.isExecutable(unix) ? unix.toString() : null;
    }

    private static void runCmd(String... args) throws Exception {
        Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
        int code = p.waitFor();
        assertEquals(0, code, "Commande keytool échouée");
    }
}
