package chaoslab.app;

import chaoslab.api.ChaosLabRestApplication;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.rmi.CoordinatorServiceImpl;
import chaoslab.rmi.RmiRegistryManager;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Point d'entrée autonome du Coordinateur ChaosLab 2.0 :
 * - Serveur UDP heartbeat (port 9876)
 * - Registre et service Java RMI (port 1099)
 * - Broker ActiveMQ embarqué + Publisher JMS (port 61616)
 * - Couche SOA & API REST Spring Boot (port 8080 par défaut)
 */
public final class CoordinatorMain {

    private CoordinatorMain() {
    }

    public static void main(String[] args) {
        CoordinatorEngine engine = new CoordinatorEngine();
        RmiRegistryManager rmiManager = new RmiRegistryManager();
        AtomicReference<ConfigurableApplicationContext> restContextRef = new AtomicReference<>();
        CountDownLatch shutdownLatch = new CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            ConfigurableApplicationContext restCtx = restContextRef.getAndSet(null);
            if (restCtx != null) {
                restCtx.close();
            }
            rmiManager.close();
            engine.close();
            shutdownLatch.countDown();
        }, "coordinator-shutdown"));

        try {
            engine.start();
            CoordinatorServiceImpl rmiService = CoordinatorServiceImpl.create(engine);
            rmiManager.startAndBind(rmiService);

            ConfigurableApplicationContext restContext = new SpringApplicationBuilder(ChaosLabRestApplication.class)
                    .registerShutdownHook(false)
                    .properties("server.port=" + ChaosConfig.REST_PORT)
                    .initializers((GenericApplicationContext ctx) ->
                            ctx.registerBean("coordinatorEngine", CoordinatorEngine.class, () -> engine,
                                    bd -> bd.setDestroyMethodName("")))
                    .run(args);
            restContextRef.set(restContext);

            ChaosLogger.info("CoordinatorMain", "=====================================================");
            ChaosLogger.info("CoordinatorMain", "ChaosLab 2.0 Coordinateur SOA démarré et prêt !");
            ChaosLogger.info("CoordinatorMain", "  UDP Heartbeat : " + ChaosConfig.COORDINATOR_HOST + ":" + ChaosConfig.UDP_HEARTBEAT_PORT);
            ChaosLogger.info("CoordinatorMain", "  Java RMI      : rmi://" + ChaosConfig.RMI_HOST + ":" + ChaosConfig.RMI_PORT + "/" + ChaosConfig.RMI_SERVICE_NAME);
            ChaosLogger.info("CoordinatorMain", "  JMS Broker    : " + ChaosConfig.JMS_BROKER_URL + " (Topic: " + ChaosConfig.JMS_TOPIC_NAME + ")");
            ChaosLogger.info("CoordinatorMain", "  API REST SOA  : http://127.0.0.1:" + ChaosConfig.REST_PORT + "/api/health");
            ChaosLogger.info("CoordinatorMain", "Appuyez sur Ctrl+C pour arrêter proprement le coordinateur.");
            ChaosLogger.info("CoordinatorMain", "=====================================================");

            shutdownLatch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            ChaosLogger.error("CoordinatorMain", "Erreur fatale du coordinateur", e);
            System.exit(1);
        } finally {
            ConfigurableApplicationContext restCtx = restContextRef.getAndSet(null);
            if (restCtx != null) {
                restCtx.close();
            }
            rmiManager.close();
            engine.close();
        }
    }
}
