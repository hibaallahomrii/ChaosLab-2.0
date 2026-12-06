package chaoslab.ui;

import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.util.TimeFormatter;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.ScaleTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.util.Locale;

/**
 * Carte visuelle sombre et interactive représentant l'un des cinq nœuds indépendants,
 * avec ses métriques temps réel (UDP, latence, score ML, tâches), animations discrètes et les six actions RMI.
 */
public final class NodeCardView extends VBox {

    private final String nodeId;
    private final Label titleLabel = new Label();
    private final Circle heartbeatPulseDot = new Circle(5, Color.web("#22c55e"));
    private final Label riskBadge = new Label("LOW");
    private final Label stateBadge = new Label("STOPPED");

    private final Label pidValue = new Label("—");
    private final Label ipValue = new Label("—");
    private final Label latencyValue = new Label("—");
    private final Label elapsedValue = new Label("—");
    private final Label totalHbValue = new Label("0");
    private final Label failuresAndTasksValue = new Label("0 / 0");
    private final Label availabilityValue = new Label("—");
    private final Label statusHintLabel = new Label("Processus arrêté");

    private final Button detailsBtn = new Button("View Details");
    private final Button stopBtn = new Button("Stop Node");
    private final Button restartBtn = new Button("Restart Node");
    private final Button failBtn = new Button("Simulate Failure");
    private final Button netLossBtn = new Button("Network Loss");
    private final Button restoreBtn = new Button("Restore Node");

    private final FadeTransition failedPulseAnimation;
    private boolean selected;
    private NodeState currentState = NodeState.STOPPED;
    private long lastObservedTotalHeartbeats = 0L;

    public NodeCardView(
            String nodeId,
            Runnable onSelect,
            NodeDetailsDialog.NodeActionHandler actionHandler) {
        this.nodeId = nodeId;

        setPadding(new Insets(14));
        setSpacing(10);
        setPrefWidth(322);
        setMinWidth(295);
        setMaxWidth(420);

        DropShadow shadow = new DropShadow();
        shadow.setColor(Color.rgb(0, 0, 0, 0.42));
        shadow.setRadius(12);
        shadow.setOffsetY(4);
        setEffect(shadow);

        setOnMouseClicked(e -> {
            if (onSelect != null) {
                onSelect.run();
            }
        });

        titleLabel.setText(nodeId);
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #f8fafc;");

        heartbeatPulseDot.setOpacity(0.2);
        Tooltip.install(heartbeatPulseDot, new Tooltip("Indicateur de réception heartbeat UDP"));

        riskBadge.setPadding(new Insets(2, 7, 2, 7));
        riskBadge.setStyle(buildRiskBadgeStyle("LOW"));
        Tooltip.install(riskBadge, new Tooltip("Niveau de risque prédit (heuristique + Isolation Forest)"));

        stateBadge.setPadding(new Insets(3, 10, 3, 10));
        stateBadge.setStyle(buildBadgeStyle(NodeState.STOPPED));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(7, heartbeatPulseDot, titleLabel, spacer, riskBadge, stateBadge);
        header.setAlignment(Pos.CENTER_LEFT);

        GridPane metrics = new GridPane();
        metrics.setHgap(12);
        metrics.setVgap(5);
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setPercentWidth(50);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setPercentWidth(50);
        metrics.getColumnConstraints().addAll(c0, c1);

        addMetricCell(metrics, 0, 0, "PID / IP", pidValue);
        addMetricCell(metrics, 1, 0, "Latence / Écoulé", latencyValue);
        addMetricCell(metrics, 0, 1, "HB reçus", totalHbValue);
        addMetricCell(metrics, 1, 1, "Pannes / Tâches", failuresAndTasksValue);
        addMetricCell(metrics, 0, 2, "Disponibilité", availabilityValue);
        addMetricCell(metrics, 1, 2, "Dernier HB", elapsedValue);

        statusHintLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #94a3b8;");
        VBox hintCell = new VBox(1, createKeyLabel("État système / Chaos"), statusHintLabel);
        GridPane.setColumnSpan(hintCell, 2);
        metrics.add(hintCell, 0, 3);

        GridPane buttonsGrid = new GridPane();
        buttonsGrid.setHgap(6);
        buttonsGrid.setVgap(6);
        for (int i = 0; i < 3; i++) {
            ColumnConstraints bc = new ColumnConstraints();
            bc.setPercentWidth(33.33);
            buttonsGrid.getColumnConstraints().add(bc);
        }

        styleNodeButton(detailsBtn, "#334155");
        styleNodeButton(stopBtn, "#475569");
        styleNodeButton(restartBtn, "#2563eb");
        styleNodeButton(failBtn, "#dc2626");
        styleNodeButton(netLossBtn, "#d97706");
        styleNodeButton(restoreBtn, "#16a34a");

        Tooltip.install(failBtn, new Tooltip("Scénario 1 : arrête réellement le processus JVM du nœud"));
        Tooltip.install(netLossBtn, new Tooltip("Scénario 2 : suspend les heartbeats UDP tout en gardant le processus actif"));

        detailsBtn.setOnAction(e -> actionHandler.onViewDetails(nodeId));
        stopBtn.setOnAction(e -> actionHandler.onStopNode(nodeId));
        restartBtn.setOnAction(e -> actionHandler.onRestartNode(nodeId));
        failBtn.setOnAction(e -> actionHandler.onSimulateFailure(nodeId));
        netLossBtn.setOnAction(e -> actionHandler.onSimulateNetworkLoss(nodeId));
        restoreBtn.setOnAction(e -> actionHandler.onRestoreNode(nodeId));

        buttonsGrid.add(detailsBtn, 0, 0);
        buttonsGrid.add(stopBtn, 1, 0);
        buttonsGrid.add(restartBtn, 2, 0);
        buttonsGrid.add(failBtn, 0, 1);
        buttonsGrid.add(netLossBtn, 1, 1);
        buttonsGrid.add(restoreBtn, 2, 1);

        getChildren().addAll(header, metrics, buttonsGrid);

        this.failedPulseAnimation = new FadeTransition(Duration.millis(650), stateBadge);
        this.failedPulseAnimation.setFromValue(1.0);
        this.failedPulseAnimation.setToValue(0.45);
        this.failedPulseAnimation.setCycleCount(Animation.INDEFINITE);
        this.failedPulseAnimation.setAutoReverse(true);

        setStyle(buildCardStyle(false, NodeState.STOPPED));
        setControlsConnected(false);
    }

    public String getNodeId() {
        return nodeId;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
        setStyle(buildCardStyle(selected, currentState));
    }

    public void setControlsConnected(boolean connected) {
        stopBtn.setDisable(!connected);
        restartBtn.setDisable(!connected);
        failBtn.setDisable(!connected);
        netLossBtn.setDisable(!connected);
        restoreBtn.setDisable(!connected);
    }

    public void update(NodeInfo info, long referenceNowMs) {
        if (info == null) {
            return;
        }
        NodeState previousState = this.currentState;
        this.currentState = info.getState();

        if (previousState != info.getState()) {
            playStateTransitionAnimation();
        }

        if (info.getState() == NodeState.FAILED) {
            if (failedPulseAnimation.getStatus() != Animation.Status.RUNNING) {
                failedPulseAnimation.playFromStart();
            }
        } else {
            failedPulseAnimation.stop();
            stateBadge.setOpacity(1.0);
        }

        if (info.getTotalHeartbeatsReceived() > lastObservedTotalHeartbeats && info.getState() == NodeState.ACTIVE) {
            playHeartbeatPulse();
        }
        lastObservedTotalHeartbeats = info.getTotalHeartbeatsReceived();

        stateBadge.setText(info.getState().name());
        stateBadge.setStyle(buildBadgeStyle(info.getState()));

        String risk = info.getRiskLevel() == null ? "LOW" : info.getRiskLevel();
        riskBadge.setText(risk);
        riskBadge.setStyle(buildRiskBadgeStyle(risk));

        setStyle(buildCardStyle(selected, info.getState()));

        String pidText = info.getPid() > 0 ? String.valueOf(info.getPid()) : "—";
        pidValue.setText(pidText + " (" + info.getIpAddress() + ")");
        ipValue.setText(info.getIpAddress());

        String latStr = info.getLatencyMs() >= 0.0
                ? String.format(Locale.ROOT, "%.0f ms", info.getLatencyMs())
                : "—";
        String elapsedStr = NodeDetailsDialog.formatElapsedSinceHeartbeat(
                info.getLastHeartbeatTimestampMs(), referenceNowMs);
        latencyValue.setText(latStr + " / " + elapsedStr);

        elapsedValue.setText(TimeFormatter.formatTimestamp(info.getLastHeartbeatTimestampMs()));
        totalHbValue.setText(info.getTotalHeartbeatsReceived()
                + (info.getLastSequenceNumber() > 0 ? " (#" + info.getLastSequenceNumber() + ")" : ""));
        failuresAndTasksValue.setText(info.getFailureCount() + " pannes / " + info.getActiveTaskCount() + " tâche(s)");
        availabilityValue.setText(info.getAvailabilityPercent() >= 0.0
                ? String.format(Locale.ROOT, "%.1f %%", info.getAvailabilityPercent())
                : "—");

        if (info.isNetworkPartitioned()) {
            String part = info.getPartitionGroup().isBlank() ? "Perte réseau" : "Partition " + info.getPartitionGroup();
            statusHintLabel.setText(part + " (PID actif)");
            statusHintLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #f59e0b;");
        } else if (info.getSimulatedDelayMs() > 0 || info.getSimulatedPacketLossPercent() > 0) {
            statusHintLabel.setText("Chaos actif : +" + info.getSimulatedDelayMs() + " ms, perte "
                    + info.getSimulatedPacketLossPercent() + "%");
            statusHintLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #f59e0b;");
        } else if (info.isProcessRunning()) {
            String scoreTxt = info.getAnomalyScore() >= 0.0
                    ? String.format(Locale.ROOT, " • ML=%.2f", info.getAnomalyScore())
                    : "";
            statusHintLabel.setText("Processus JVM actif" + scoreTxt);
            statusHintLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #22c55e;");
        } else {
            statusHintLabel.setText("Processus arrêté");
            statusHintLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #64748b;");
        }
    }

    private void playHeartbeatPulse() {
        heartbeatPulseDot.setFill(Color.web("#22c55e"));
        FadeTransition ft = new FadeTransition(Duration.millis(420), heartbeatPulseDot);
        ft.setFromValue(1.0);
        ft.setToValue(0.25);
        ft.play();
    }

    private void playStateTransitionAnimation() {
        ScaleTransition st = new ScaleTransition(Duration.millis(180), this);
        st.setFromX(1.0);
        st.setFromY(1.0);
        st.setToX(1.02);
        st.setToY(1.02);
        st.setAutoReverse(true);
        st.setCycleCount(2);
        st.play();
    }

    private static void addMetricCell(GridPane grid, int col, int row, String key, Label valueLabel) {
        valueLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #f1f5f9;");
        VBox box = new VBox(1, createKeyLabel(key), valueLabel);
        grid.add(box, col, row);
    }

    private static Label createKeyLabel(String text) {
        Label lbl = new Label(text);
        lbl.setStyle("-fx-font-size: 10.5px; -fx-text-fill: #64748b;");
        return lbl;
    }

    private static void styleNodeButton(Button btn, String colorHex) {
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.getStyleClass().add("node-action-btn");
        btn.setStyle("-fx-background-color: " + colorHex + ";");
    }

    public static String colorHexForState(NodeState state) {
        return switch (state) {
            case ACTIVE -> "#22c55e";
            case SUSPECT -> "#f59e0b";
            case FAILED -> "#ef4444";
            case RECOVERING -> "#3b82f6";
            case STOPPED -> "#64748b";
        };
    }

    public static String colorHexForRisk(String riskLevel) {
        if (riskLevel == null) {
            return "#334155";
        }
        return switch (riskLevel.toUpperCase(Locale.ROOT)) {
            case "CRITICAL" -> "#be123c";
            case "HIGH" -> "#dc2626";
            case "MEDIUM" -> "#d97706";
            default -> "#1e293b";
        };
    }

    private static String buildBadgeStyle(NodeState state) {
        return "-fx-background-color: " + colorHexForState(state) + "; -fx-text-fill: #ffffff; "
                + "-fx-font-size: 10.5px; -fx-font-weight: bold; -fx-background-radius: 999;";
    }

    private static String buildRiskBadgeStyle(String risk) {
        return "-fx-background-color: " + colorHexForRisk(risk) + "; -fx-text-fill: #e2e8f0; "
                + "-fx-font-size: 9.5px; -fx-font-weight: bold; -fx-background-radius: 999;";
    }

    private static String buildCardStyle(boolean selected, NodeState state) {
        String borderColor = selected ? "#38bdf8" : switch (state) {
            case FAILED -> "#ef4444";
            case SUSPECT -> "#f59e0b";
            case ACTIVE -> "#1e3a2f";
            case RECOVERING -> "#1d4ed8";
            case STOPPED -> "#26354d";
        };
        String borderWidth = (selected || state == NodeState.FAILED) ? "1.8" : "1.1";
        return "-fx-background-color: #162033; "
                + "-fx-border-color: " + borderColor + "; "
                + "-fx-border-width: " + borderWidth + "; "
                + "-fx-border-radius: 10; -fx-background-radius: 10; -fx-cursor: hand;";
    }
}
