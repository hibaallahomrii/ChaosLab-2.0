package chaoslab.soa;

/**
 * Exception levée lorsqu'un identifiant de nœud demandé via l'architecture SOA n'existe pas.
 */
public class NodeNotFoundException extends RuntimeException {

    public NodeNotFoundException(String nodeId) {
        super("Nœud introuvable : " + nodeId + " (identifiants valides : Node-1 à Node-5)");
    }
}
