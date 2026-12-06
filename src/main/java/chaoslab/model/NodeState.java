package chaoslab.model;

/**
 * États possibles d'un nœud dans la machine à états de détection des pannes.
 */
public enum NodeState {
    STOPPED,
    ACTIVE,
    SUSPECT,
    FAILED,
    RECOVERING
}
