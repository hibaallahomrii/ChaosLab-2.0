package chaoslab.security;

import javax.rmi.ssl.SslRMIClientSocketFactory;
import javax.rmi.ssl.SslRMIServerSocketFactory;

/**
 * Fournit les SocketFactory TLS pour Java RMI lorsque {@link SecurityConfig#isTlsEnabled()} est actif.
 */
public final class RmiSslSocketFactoryProvider {

    private RmiSslSocketFactoryProvider() {
    }

    public static SslFactories createFromEnvIfEnabled() throws Exception {
        if (!SecurityConfig.isTlsEnabled()) {
            return null;
        }
        TlsContextFactory.TlsMaterial material = TlsContextFactory.createFromEnv();
        if (SecurityConfig.getTrustStorePath() != null && !SecurityConfig.getTrustStorePath().isBlank()) {
            System.setProperty("javax.net.ssl.trustStore", SecurityConfig.getTrustStorePath());
            System.setProperty("javax.net.ssl.trustStorePassword", SecurityConfig.getTrustStorePassword());
            System.setProperty("javax.net.ssl.trustStoreType", SecurityConfig.getTrustStoreType());
        }
        if (SecurityConfig.getKeyStorePath() != null && !SecurityConfig.getKeyStorePath().isBlank()) {
            System.setProperty("javax.net.ssl.keyStore", SecurityConfig.getKeyStorePath());
            System.setProperty("javax.net.ssl.keyStorePassword", SecurityConfig.getKeyStorePassword());
            System.setProperty("javax.net.ssl.keyStoreType", SecurityConfig.getKeyStoreType());
        }
        SslRMIClientSocketFactory csf = new SslRMIClientSocketFactory();
        SslRMIServerSocketFactory ssf = new SslRMIServerSocketFactory(
                material.sslContext(),
                null,
                null,
                SecurityConfig.isNeedClientAuth()
        );
        return new SslFactories(csf, ssf);
    }

    public record SslFactories(
            SslRMIClientSocketFactory clientSocketFactory,
            SslRMIServerSocketFactory serverSocketFactory
    ) {
    }
}
