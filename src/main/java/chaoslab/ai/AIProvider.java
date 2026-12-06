package chaoslab.ai;

/**
 * Interface d'abstraction permettant de brancher un fournisseur d'IA externe ou le mode démo local.
 */
public interface AIProvider {

    String getProviderName();

    boolean isExternalConfigured();

    String ask(String userQuestion, ClusterContext context);
}
