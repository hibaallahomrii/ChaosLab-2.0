package chaoslab.app;

import chaoslab.ui.ChaosLabController;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Application JavaFX ChaosLab.
 */
public class ChaosLabApp extends Application {

    private ChaosLabController controller;

    @Override
    public void start(Stage primaryStage) {
        this.controller = new ChaosLabController();

        Scene scene = new Scene(controller.getRoot(), 1340, 840);
        var cssUrl = ChaosLabApp.class.getResource("/styles/chaoslab-dark.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
        primaryStage.setTitle("ChaosLab 2.0 — Plateforme intelligente de supervision et tolérance aux pannes");
        primaryStage.setMinWidth(1080);
        primaryStage.setMinHeight(700);
        primaryStage.setScene(scene);
        primaryStage.setOnCloseRequest(event -> controller.shutdown());
        primaryStage.show();

        controller.start();
    }

    @Override
    public void stop() {
        if (controller != null) {
            controller.shutdown();
        }
    }

    public static void launchUi(String[] args) {
        launch(args);
    }
}
