package chaoslab.jms;

import chaoslab.model.ChaosEvent;
import chaoslab.model.NodeEventType;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;
import jakarta.jms.Connection;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import jakarta.jms.Topic;
import org.apache.activemq.ActiveMQConnectionFactory;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Abonné JMS réel écoutant le Topic "chaoslab.events" pour recevoir en temps réel
 * les événements du cluster (supporte TCP et TLS/SSL).
 */
public final class JmsEventSubscriber implements AutoCloseable {

    private final String brokerUrl;
    private final String topicName;
    private final Consumer<ChaosEvent> listener;

    private Connection connection;
    private Session session;
    private MessageConsumer consumer;
    private volatile boolean connected;

    public JmsEventSubscriber(Consumer<ChaosEvent> listener) {
        this(ChaosConfig.JMS_BROKER_URL, ChaosConfig.JMS_TOPIC_NAME, listener);
    }

    public JmsEventSubscriber(String brokerUrl, String topicName, Consumer<ChaosEvent> listener) {
        this.brokerUrl = brokerUrl;
        this.topicName = topicName;
        this.listener = Objects.requireNonNull(listener, "listener ne doit pas être null");
    }

    public synchronized boolean connect() {
        if (connected) {
            return true;
        }
        try {
            ActiveMQConnectionFactory factory = JmsEventPublisher.buildConnectionFactory(brokerUrl);
            connection = factory.createConnection();
            session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
            Topic topic = session.createTopic(topicName);
            consumer = session.createConsumer(topic);
            consumer.setMessageListener(this::onMessage);
            connection.start();
            connected = true;
            ChaosLogger.info("JMS-Subscriber", "Abonné au Topic JMS '" + topicName + "'");
            return true;
        } catch (Exception e) {
            ChaosLogger.warn("JMS-Subscriber", "Abonnement JMS indisponible : " + e.getMessage());
            connected = false;
            closeResources();
            return false;
        }
    }

    private void onMessage(Message message) {
        if (!(message instanceof TextMessage textMessage)) {
            return;
        }
        try {
            String raw = textMessage.getText();
            ChaosEvent parsed = parsePayload(raw);
            listener.accept(parsed);
        } catch (Exception e) {
            ChaosLogger.warn("JMS-Subscriber", "Message JMS ignoré : " + e.getMessage());
        }
    }

    public static ChaosEvent parsePayload(String raw) {
        String[] parts = raw.split("\\|", 5);
        if (parts.length < 5) {
            throw new IllegalArgumentException("Payload JMS invalide : " + raw);
        }
        long timestampMs = Long.parseLong(parts[0]);
        String nodeId = parts[1];
        NodeEventType type = NodeEventType.valueOf(parts[2]);
        long detectionDurationMs = Long.parseLong(parts[3]);
        String msg = parts[4];
        return new ChaosEvent(timestampMs, nodeId, type, msg, detectionDurationMs, "JMS_TOPIC");
    }

    public boolean isConnected() {
        return connected;
    }

    @Override
    public synchronized void close() {
        connected = false;
        closeResources();
    }

    private void closeResources() {
        closeQuietly(consumer);
        closeQuietly(session);
        closeQuietly(connection);
        consumer = null;
        session = null;
        connection = null;
    }

    private static void closeQuietly(AutoCloseable resource) {
        if (resource != null) {
            try {
                resource.close();
            } catch (Exception ignored) {
            }
        }
    }
}
