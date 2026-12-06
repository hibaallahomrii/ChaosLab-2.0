package chaoslab.simulation;

/**
 * Scénarios de simulation des pannes disponibles dans ChaosLab.
 */
public enum SimulationScenario {
    /**
     * Scénario 1 : Arrêt réel du processus Java indépendant d'un nœud.
     * Le coordinateur détecte l'absence de heartbeats (ACTIVE -> SUSPECT -> FAILED).
     */
    NODE_PROCESS_CRASH,

    /**
     * Scénario 2 : Panne réseau simulée.
     * Le processus Java continue de fonctionner mais cesse d'émettre ses heartbeats UDP.
     */
    SIMULATED_NETWORK_LOSS
}
