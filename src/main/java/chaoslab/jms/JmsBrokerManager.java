package chaoslab.jms;

import chaoslab.security.SecurityConfig;
import chaoslab.security.TlsContextFactory;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;
import org.apache.activemq.broker.BrokerPlugin;
import org.apache.activemq.broker.BrokerService;
import org.apache.activemq.broker.SslBrokerService;
import org.apache.activemq.security.AuthenticationUser;
import org.apache.activemq.security.SimpleAuthenticationPlugin;

import java.security.SecureRandom;
import java.util.List;

/**
 * Gère le broker JMS Apache ActiveMQ 6.1 embarqué dans le coordinateur.
 * Supporte TCP standard par défaut ou TLS/SSL + authentification optionnelle via {@link SecurityConfig}.
 */
public final class JmsBrokerManager implements AutoCloseable {

    private final String brokerUrl;
    private BrokerService brokerService;
    private volatile boolean started;

    public JmsBrokerManager() {
        this(ChaosConfig.JMS_BROKER_BIND_URL);
    }

    public JmsBrokerManager(String brokerUrl) {
        this.brokerUrl = brokerUrl;
    }

    public synchronized boolean start() {
        if (started) {
            return true;
        }
        try {
            boolean useTls = SecurityConfig.isTlsEnabled() || (brokerUrl != null && brokerUrl.startsWith("ssl://"));
            String effectiveUrl = resolveEffectiveUrl(brokerUrl, useTls);

            BrokerService broker;
            if (useTls) {
                SslBrokerService sslBroker = new SslBrokerService();
                configureBaseBroker(sslBroker);
                TlsContextFactory.TlsMaterial material = TlsContextFactory.createFromEnv();
                String sslUrl = effectiveUrl;
                if (SecurityConfig.isNeedClientAuth() && !sslUrl.contains("needClientAuth")) {
                    sslUrl += (sslUrl.contains("?") ? "&" : "?") + "transport.needClientAuth=true";
                }
                sslBroker.addSslConnector(sslUrl, material.keyManagers(), material.trustManagers(), new SecureRandom());
                broker = sslBroker;
            } else {
                broker = new BrokerService();
                configureBaseBroker(broker);
                broker.addConnector(effectiveUrl);
            }

            configureOptionalAuthentication(broker);
            broker.start();
            broker.waitUntilStarted();
            this.brokerService = broker;
            this.started = true;
            ChaosLogger.info("JMS-Broker", "Broker ActiveMQ démarré sur " + effectiveUrl + (useTls ? " [TLS]" : ""));
            return true;
        } catch (Exception e) {
            ChaosLogger.warn("JMS-Broker", "Broker JMS indisponible (le système continue via UDP+RMI) : " + e.getMessage());
            this.started = false;
            return false;
        }
    }

    private static void configureBaseBroker(BrokerService broker) {
        broker.setBrokerName("chaoslab-broker");
        broker.setPersistent(false);
        broker.setUseJmx(false);
        broker.setUseShutdownHook(false);
    }

    private static void configureOptionalAuthentication(BrokerService broker) {
        String user = SecurityConfig.getJmsUsername();
        if (user != null && !user.isBlank()) {
            String password = SecurityConfig.getJmsPassword();
            AuthenticationUser authUser = new AuthenticationUser(user, password, "admins,publishers,consumers");
            SimpleAuthenticationPlugin authPlugin = new SimpleAuthenticationPlugin(List.of(authUser));
            broker.setPlugins(new BrokerPlugin[]{authPlugin});
            ChaosLogger.info("JMS-Broker", "Authentification JMS activée pour l'utilisateur '" + user + "'");
        }
    }

    static String resolveEffectiveUrl(String url, boolean useTls) {
        String base = (url == null || url.isBlank()) ? ChaosConfig.JMS_BROKER_URL : url.trim();
        if (useTls && base.startsWith("tcp://")) {
            return "ssl://" + base.substring("tcp://".length());
        }
        return base;
    }

    public boolean isStarted() {
        return started;
    }

    @Override
    public synchronized void close() {
        started = false;
        if (brokerService != null) {
            try {
                brokerService.stop();
                brokerService.waitUntilStopped();
                ChaosLogger.info("JMS-Broker", "Broker ActiveMQ arrêté");
            } catch (Exception e) {
                ChaosLogger.warn("JMS-Broker", "Erreur lors de l'arrêt du broker JMS : " + e.getMessage());
            }
            brokerService = null;
        }
    }
}
