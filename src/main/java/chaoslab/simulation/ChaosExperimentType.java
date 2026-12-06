package chaoslab.simulation;

/**
 * Catalogue complet des expériences Chaos disponibles dans ChaosLab 2.0.
 */
public enum ChaosExperimentType {
    PROCESS_CRASH("Arrêt brutal du processus JVM"),
    NETWORK_FAILURE("Coupure réseau complète (processus actif)"),
    NETWORK_PARTITION("Partition réseau par groupe logique (Split Brain)"),
    NETWORK_DELAY("Latence réseau injectée sur les heartbeats (ms)"),
    PACKET_LOSS("Perte de paquets UDP probabiliste (%)"),
    INTERMITTENT_FAILURE("Panne intermittente (coupures / reprises cycliques)"),
    REPEATED_FAILURE("Pannes répétées contrôlées"),
    RECOVERY_SCENARIO("Scénario complet de panne suivie de restauration automatique");

    private final String description;

    ChaosExperimentType(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
