package chaoslab.rmi;

import chaoslab.security.RmiSslSocketFactoryProvider;
import chaoslab.security.SecurityConfig;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import java.rmi.NoSuchObjectException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.RMIClientSocketFactory;
import java.rmi.server.RMIServerSocketFactory;
import java.rmi.server.UnicastRemoteObject;

/**
 * Démarre le registre RMI local et enregistre le service {@link CoordinatorService}.
 * Active TLS automatiquement lorsque {@link SecurityConfig#isTlsEnabled()} vaut {@code true}.
 */
public final class RmiRegistryManager implements AutoCloseable {

    private Registry registry;
    private CoordinatorServiceImpl exportedService;
    private boolean tlsActive;

    public synchronized void startAndBind(CoordinatorServiceImpl service) throws RemoteException {
        System.setProperty("java.rmi.server.hostname", ChaosConfig.RMI_HOST);
        this.exportedService = service;

        RmiSslSocketFactoryProvider.SslFactories sslFactories = null;
        if (SecurityConfig.isTlsEnabled()) {
            try {
                sslFactories = RmiSslSocketFactoryProvider.createFromEnvIfEnabled();
            } catch (Exception e) {
                throw new RemoteException("Impossible d'initialiser TLS pour le registre RMI : " + e.getMessage(), e);
            }
        }

        if (sslFactories != null) {
            this.tlsActive = true;
            this.registry = createOrGetRegistry(
                    ChaosConfig.RMI_HOST,
                    ChaosConfig.RMI_PORT,
                    sslFactories.clientSocketFactory(),
                    sslFactories.serverSocketFactory()
            );
        } else {
            this.tlsActive = false;
            try {
                this.registry = LocateRegistry.createRegistry(ChaosConfig.RMI_PORT);
                ChaosLogger.info("RMI-Registry", "Registre RMI créé sur le port " + ChaosConfig.RMI_PORT);
            } catch (RemoteException alreadyExists) {
                this.registry = LocateRegistry.getRegistry(ChaosConfig.RMI_HOST, ChaosConfig.RMI_PORT);
                ChaosLogger.info("RMI-Registry", "Registre RMI existant réutilisé sur le port " + ChaosConfig.RMI_PORT);
            }
        }

        this.registry.rebind(ChaosConfig.RMI_SERVICE_NAME, service);
        ChaosLogger.info("RMI-Registry", "Service enregistré sous le nom '" + ChaosConfig.RMI_SERVICE_NAME
                + "'" + (tlsActive ? " [TLS]" : ""));
    }

    private Registry createOrGetRegistry(
            String host,
            int port,
            RMIClientSocketFactory csf,
            RMIServerSocketFactory ssf) throws RemoteException {
        try {
            Registry reg = LocateRegistry.createRegistry(port, csf, ssf);
            ChaosLogger.info("RMI-Registry", "Registre RMI TLS créé sur le port " + port);
            return reg;
        } catch (RemoteException alreadyExists) {
            ChaosLogger.info("RMI-Registry", "Registre RMI TLS existant réutilisé sur le port " + port);
            return LocateRegistry.getRegistry(host, port, csf);
        }
    }

    public boolean isTlsActive() {
        return tlsActive;
    }

    @Override
    public synchronized void close() {
        if (registry != null) {
            try {
                registry.unbind(ChaosConfig.RMI_SERVICE_NAME);
            } catch (Exception ignored) {
            }
        }
        if (exportedService != null) {
            try {
                UnicastRemoteObject.unexportObject(exportedService, true);
            } catch (NoSuchObjectException ignored) {
            }
            exportedService = null;
        }
        if (registry != null) {
            try {
                UnicastRemoteObject.unexportObject(registry, true);
            } catch (NoSuchObjectException ignored) {
            }
            registry = null;
        }
        ChaosLogger.info("RMI-Registry", "Service RMI libéré proprement");
    }
}
