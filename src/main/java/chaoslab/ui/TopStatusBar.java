package chaoslab.ui;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Barre supérieure affichant le nom de la plateforme, l'état RMI/ActiveMQ,
 * le nombre de nœuds actifs, l'heure actuelle et les actions de simulation.
 */
public final class TopStatusBar extends HBox {

    private static final DateTimeFormatter CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Label pageTitleLabel = new Label("ChaosLab — Dashboard");
    private final Label pageSubtitleLabel = new Label(UiViewId.DASHBOARD.getSubtitle());

    private final Label rmiBadge = new Label("Coordinateur RMI : Déconnecté");
    private final Label jmsBadge = new Label("ActiveMQ JMS : Inactif");
    private final Label activeNodesBadge = new Label("Actifs : 0 / 5");
    private final Label clockLabel = new Label(LocalTime.now().format(CLOCK_FMT));

    private final Button reconnectBtn = new Button("Reconnecter");
    private final Button startSimBtn = new Button("▶ Démarrer");
    private final Button stopSimBtn = new Button("■ Arrêter");

    private final Timeline clockTimeline;

    public TopStatusBar() {
        getStyleClass().add("topbar");
        setPadding(new Insets(12, 18, 12, 18));
        setSpacing(10);
        setAlignment(Pos.CENTER_LEFT);

        pageTitleLabel.getStyleClass().add("page-title");
        pageSubtitleLabel.getStyleClass().add("page-subtitle");
        VBox titleGroup = new VBox(2, pageTitleLabel, pageSubtitleLabel);

        rmiBadge.getStyleClass().add("status-pill");
        jmsBadge.getStyleClass().add("status-pill");
        activeNodesBadge.getStyleClass().add("status-pill");
        clockLabel.getStyleClass().add("clock-pill");

        reconnectBtn.getStyleClass().add("btn-secondary");
        startSimBtn.getStyleClass().add("btn-success");
        stopSimBtn.getStyleClass().add("btn-danger");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        getChildren().addAll(
                titleGroup,
                spacer,
                activeNodesBadge,
                rmiBadge,
                jmsBadge,
                clockLabel,
                reconnectBtn,
                startSimBtn,
                stopSimBtn
        );

        updateStatus(false, false, 0, false);

        this.clockTimeline = new Timeline(new KeyFrame(Duration.seconds(1), e ->
                clockLabel.setText(LocalTime.now().format(CLOCK_FMT))));
        this.clockTimeline.setCycleCount(Animation.INDEFINITE);
        this.clockTimeline.play();
    }

    public void setActivePage(UiViewId viewId) {
        pageTitleLabel.setText("ChaosLab — " + viewId.getTitle());
        pageSubtitleLabel.setText(viewId.getSubtitle());
    }

    public void updateStatus(boolean rmiOnline, boolean jmsActive, int activeNodes, boolean simRunning) {
        rmiBadge.setText(rmiOnline ? "Coordinateur : En ligne" : "Coordinateur : Hors ligne");
        rmiBadge.setStyle("-fx-background-color: " + (rmiOnline ? "#16a34a" : "#dc2626") + ";");

        jmsBadge.setText(jmsActive ? "ActiveMQ : Connecté" : "ActiveMQ : Inactif");
        jmsBadge.setStyle("-fx-background-color: " + (jmsActive ? "#0284c7" : "#475569") + ";");

        activeNodesBadge.setText("Nœuds actifs : " + activeNodes + " / 5");
        String activeBg = activeNodes == 5 ? "#15803d" : (activeNodes > 0 ? "#b45309" : "#334155");
        activeNodesBadge.setStyle("-fx-background-color: " + activeBg + ";");

        startSimBtn.setDisable(!rmiOnline);
        stopSimBtn.setDisable(!rmiOnline || (!simRunning && activeNodes == 0));
    }

    public void setOnReconnect(Runnable action) {
        reconnectBtn.setOnAction(e -> action.run());
    }

    public void setOnStartSimulation(Runnable action) {
        startSimBtn.setOnAction(e -> action.run());
    }

    public void setOnStopSimulation(Runnable action) {
        stopSimBtn.setOnAction(e -> action.run());
    }

    public void stopClock() {
        clockTimeline.stop();
    }
}
