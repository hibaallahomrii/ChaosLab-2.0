package chaoslab.api;

import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.util.ChaosLogger;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

import java.io.IOException;

/**
 * Application Spring Boot exposant la couche REST SOA de ChaosLab 2.0.
 * Peut être démarrée directement par {@link chaoslab.app.CoordinatorMain} en partageant
 * le même {@link CoordinatorEngine}, ou de façon autonome.
 */
@SpringBootApplication(scanBasePackages = {"chaoslab.api", "chaoslab.soa"})
public class ChaosLabRestApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChaosLabRestApplication.class, args);
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(CoordinatorEngine.class)
    @ConditionalOnProperty(name = "chaoslab.standalone.engine", havingValue = "true", matchIfMissing = true)
    public CoordinatorEngine standaloneCoordinatorEngine() throws IOException {
        CoordinatorEngine engine = new CoordinatorEngine();
        engine.start();
        ChaosLogger.info("REST-SOA", "CoordinatorEngine démarré en mode Spring Boot autonome");
        return engine;
    }
}
