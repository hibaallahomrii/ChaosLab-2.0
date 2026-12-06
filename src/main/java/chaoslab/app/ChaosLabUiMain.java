package chaoslab.app;

/**
 * Point d'entrée principal de l'interface graphique JavaFX.
 * Séparé de {@link ChaosLabApp} pour garantir la compatibilité avec Java 17
 * lors du lancement via Maven javafx:run ou classpath direct.
 */
public final class ChaosLabUiMain {

    private ChaosLabUiMain() {
    }

    public static void main(String[] args) {
        ChaosLabApp.launchUi(args);
    }
}
