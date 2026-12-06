package chaoslab.jms;

import chaoslab.model.ChaosEvent;
import chaoslab.security.SecurityConfig;
import chaoslab.security.TlsContextFactory;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;
import jakarta.jms.Connection;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSException;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import jakarta.jms.Topic;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.ActiveMQSslConnectionFactory;

import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Producteur JMS réel publiant les événements du cluster sur le Topic ActiveMQ "chaoslab.events".
 * Supporte TCP standard ou TLS/SSL + identifiants optionnels via {@link SecurityConfig}.
 */
public final class JmsEventPublisher implements AutoCloseable {

    private final String brokerUrl;
    private final String topicName;
    private final ExecutorService publishExecutor;

    private Connection connection;
    private Session session;
    private MessageProducer producer;
    private volatile boolean active;

    public JmsEventPublisher() {
        this(ChaosConfig.JMS_BROKER_URL, ChaosConfig.JMS_TOPIC_NAME);
    }

    public JmsEventPublisher(String brokerUrl, String topicName) {
        this.brokerUrl = brokerUrl;
        this.topicName = topicName;
        this.publishExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "jms-publisher");
            t.setDaemon(true);
            return t;
        });
    }

    public synchronized boolean connect() {
        if (active) {
            return true;
        }
        try {
            ActiveMQConnectionFactory factory = buildConnectionFactory(brokerUrl);
            connection = factory.createConnection();
            connection.start();
            session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
            Topic topic = session.createTopic(topicName);
            producer = session.createProducer(topic);
            producer.setDeliveryMode(DeliveryMode.NON_PERSISTENT);
            active = true;
            ChaosLogger.info("JMS-Publisher", "Connecté au Topic JMS '" + topicName + "'");
            return true;
        } catch (Exception e) {
            ChaosLogger.warn("JMS-Publisher", "Connexion JMS impossible : " + e.getMessage());
            active = false;
            return false;
        }
    }

    static ActiveMQConnectionFactory buildConnectionFactory(String rawUrl) throws Exception {
        boolean useTls = SecurityConfig.isTlsEnabled() || (rawUrl != null && rawUrl.startsWith("ssl://"));
        String effectiveUrl = JmsBrokerManager.resolveEffectiveUrl(rawUrl, useTls);

        ActiveMQConnectionFactory factory;
        if (useTls) {
            ActiveMQSslConnectionFactory sslFactory = new ActiveMQSslConnectionFactory(effectiveUrl);
            TlsContextFactory.TlsMaterial material = TlsContextFactory.createFromEnv();
            sslFactory.setKeyAndTrustManagers(material.keyManagers(), material.trustManagers(), new SecureRandom());
            factory = sslFactory;
        } else {
            factory = new ActiveMQConnectionFactory(effectiveUrl);
        }

        String user = SecurityConfig.getJmsUsername();
        if (user != null && !user.isBlank()) {
            factory.setUserName(user);
            factory.setPassword(SecurityConfig.getJmsPassword());
        }
        return factory;
    }

    public void publishAsync(ChaosEvent event) {
        if (!active || event == null) {
            return;
        }
        publishExecutor.submit(() -> publishInternal(event));
    }

    private synchronized void publishInternal(ChaosEvent event) {
        if (!active || session == null || producer == null) {
            return;
        }
        try {
            String safeMsg = event.getMessage() == null ? "" : event.getMessage().replace('\n', ' ');
            String payload = event.getTimestampMs() + "|"
                    + (event.getNodeId() == null ? "CLUSTER" : event.getNodeId()) + "|"
                    + event.getType().name() + "|"
                    + event.getDetectionDurationMs() + "|"
                    + safeMsg;
            TextMessage textMessage = session.createTextMessage(payload);
            producer.send(textMessage);
        } catch (JMSException e) {
            ChaosLogger.warn("JMS-Publisher", "Échec publication événement JMS : " + e.getMessage());
        }
    }

    public boolean isActive() {
        return active;
    }

    @Override
    public synchronized void close() {
        active = false;
        publishExecutor.shutdownNow();
        closeQuietly(producer);
        closeQuietly(session);
        closeQuietly(connection);
        producer = null;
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
