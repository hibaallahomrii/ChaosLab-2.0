package chaoslab.security;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;

/**
 * Fabrique de contextes TLS (KeyManager / TrustManager / SSLContext) à partir de KeyStore et TrustStore
 * configurés via variables d'environnement ou paramètres explicites.
 */
public final class TlsContextFactory {

    private TlsContextFactory() {
    }

    public static TlsMaterial createFromEnv() throws Exception {
        return create(
                SecurityConfig.getKeyStorePath(),
                SecurityConfig.getKeyStorePassword(),
                SecurityConfig.getKeyStoreType(),
                SecurityConfig.getTrustStorePath(),
                SecurityConfig.getTrustStorePassword(),
                SecurityConfig.getTrustStoreType()
        );
    }

    public static TlsMaterial create(
            String keyStorePath,
            String keyStorePassword,
            String keyStoreType,
            String trustStorePath,
            String trustStorePassword,
            String trustStoreType) throws Exception {
        KeyManager[] keyManagers = null;
        if (keyStorePath != null && !keyStorePath.isBlank()) {
            KeyStore ks = loadStore(keyStorePath, keyStorePassword, keyStoreType);
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(ks, keyStorePassword == null ? new char[0] : keyStorePassword.toCharArray());
            keyManagers = kmf.getKeyManagers();
        }

        TrustManager[] trustManagers = null;
        if (trustStorePath != null && !trustStorePath.isBlank()) {
            KeyStore ts = loadStore(trustStorePath, trustStorePassword, trustStoreType);
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ts);
            trustManagers = tmf.getTrustManagers();
        }

        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keyManagers, trustManagers, new SecureRandom());
        return new TlsMaterial(context, keyManagers, trustManagers);
    }

    private static KeyStore loadStore(String filePath, String password, String type) throws Exception {
        String storeType = (type == null || type.isBlank()) ? "PKCS12" : type;
        KeyStore store = KeyStore.getInstance(storeType);
        Path path = Path.of(filePath);
        if (!Files.exists(path)) {
            throw new IllegalStateException("Fichier keystore/truststore introuvable : " + path.toAbsolutePath());
        }
        try (InputStream in = Files.newInputStream(path)) {
            store.load(in, password == null ? new char[0] : password.toCharArray());
        }
        return store;
    }

    public record TlsMaterial(
            SSLContext sslContext,
            KeyManager[] keyManagers,
            TrustManager[] trustManagers
    ) {
    }
}
