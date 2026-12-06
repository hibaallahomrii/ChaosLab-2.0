package chaoslab.ui;

import chaoslab.model.ChaosEvent;
import chaoslab.model.NodeInfo;
import chaoslab.util.ChaosConfig;
import chaoslab.util.TimeFormatter;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.List;
import java.util.Locale;

/**
 * Fenêtre détaillée affichant en temps réel toutes les métriques (UDP, latence, ML, tâches, CPU/RAM)
 * et l'historique d'événements d'un nœud spécifique.
 */
public final class NodeDetailsDialog {

    private final String nodeId;
    private final Stage stage;
    private final Label stateBadge = new Label("STOPPED");
    private final Label pidValue = new Label("—");
    private final Label ipValue = new Label("—");
    private final Label portValue = new Label();
    private final Label lastHbValue = new Label("—");
    private final Label elapsedValue = new Label("—");
    private final Label seqValue = new Label("—");
    private final Label totalHbValue = new Label("0");
    private final Label failuresValue = new Label("0");
    private final Label availabilityValue = new Label("—");
    private final Label detectionValue = new Label("—");
    private final Label latencyValue = new Label("—");
    private final Label lossAndMissingValue = new Label("—");
    private final Label mlRiskValue = new Label("LOW");
    private final Label cpuMemValue = new Label("Indisponible");
    private final Label runtimeModeValue = new Label("Arrêté");
    private final ObservableList<String> nodeEvents = FXCollections.observableArrayList();

    public NodeDetailsDialog(String nodeId, NodeActionHandler actionHandler) {
        this.nodeId = nodeId;
        this.stage = new Stage();
        this.stage.setTitle("ChaosLab 2.0 — Détails de " + nodeId);
        this.stage.setMinWidth(620);
        this.stage.setMinHeight(580);

        VBox root = new VBox(14);
        root.setPadding(new Insets(18));
        root.setStyle("-fx-background-color: #0b1120;");

        Label title = new Label(nodeId);
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: #f8fafc;");
        stateBadge.setPadding(new Insets(4, 12, 4, 12));
        stateBadge.setStyle("-fx-background-color: #64748b; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 999;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(10, title, spacer, stateBadge);
        header.setAlignment(Pos.CENTER_LEFT);

        portValue.setText("TCP " + ChaosConfig.controlPortForNode(nodeId) + " → UDP " + ChaosConfig.UDP_HEARTBEAT_PORT);

        GridPane grid = new GridPane();
        grid.getStyleClass().add("dark-panel");
        grid.setPadding(new Insets(14));
        grid.setHgap(24);
        grid.setVgap(9);

        addRow(grid, 0, 0, "PID du processus", pidValue);
        addRow(grid, 0, 1, "Adresse IP", ipValue);
        addRow(grid, 1, 0, "Ports transport", portValue);
        addRow(grid, 1, 1, "Mode exécution", runtimeModeValue);
        addRow(grid, 2, 0, "Dernier heartbeat", lastHbValue);
        addRow(grid, 2, 1, "Temps écoulé", elapsedValue);
        addRow(grid, 3, 0, "Dernière séquence", seqValue);
        addRow(grid, 3, 1, "Heartbeats reçus", totalHbValue);
        addRow(grid, 4, 0, "Nombre de pannes", failuresValue);
        addRow(grid, 4, 1, "Disponibilité", availabilityValue);
        addRow(grid, 5, 0, "Dernière détection", detectionValue);
        addRow(grid, 5, 1, "Latence UDP", latencyValue);
        addRow(grid, 6, 0, "Pertes / Manquants", lossAndMissingValue);
        addRow(grid, 6, 1, "Risque / Score ML", mlRiskValue);
        addRow(grid, 7, 0, "CPU / RAM JVM", cpuMemValue);

        Button stopBtn = new Button("Stop Node");
        stopBtn.getStyleClass().add("btn-secondary");
        stopBtn.setOnAction(e -> actionHandler.onStopNode(nodeId));

        Button restartBtn = new Button("Restart Node");
        restartBtn.getStyleClass().add("btn-primary");
        restartBtn.setOnAction(e -> actionHandler.onRestartNode(nodeId));

        Button crashBtn = new Button("Simulate Failure");
        crashBtn.getStyleClass().add("btn-danger");
        crashBtn.setOnAction(e -> actionHandler.onSimulateFailure(nodeId));

        Button netLossBtn = new Button("Simulate Network Loss");
        netLossBtn.getStyleClass().add("btn-warning");
        netLossBtn.setOnAction(e -> actionHandler.onSimulateNetworkLoss(nodeId));

        Button restoreBtn = new Button("Restore Node");
        restoreBtn.getStyleClass().add("btn-success");
        restoreBtn.setOnAction(e -> actionHandler.onRestoreNode(nodeId));

        HBox actionsBar = new HBox(8, stopBtn, restartBtn, crashBtn, netLossBtn, restoreBtn);
        actionsBar.setAlignment(Pos.CENTER_LEFT);

        Label eventsTitle = new Label("Historique récent pour " + nodeId);
        eventsTitle.getStyleClass().add("section-title");

        ListView<String> eventsList = new ListView<>(nodeEvents);
        VBox.setVgrow(eventsList, Priority.ALWAYS);

        Button closeBtn = new Button("Fermer");
        closeBtn.getStyleClass().add("btn-secondary");
        closeBtn.setOnAction(e -> stage.close());
        HBox footer = new HBox(closeBtn);
        footer.setAlignment(Pos.CENTER_RIGHT);

        root.getChildren().addAll(header, grid, actionsBar, eventsTitle, eventsList, footer);

        Scene scene = new Scene(root, 690, 620);
        var cssUrl = NodeDetailsDialog.class.getResource("/styles/chaoslab-dark.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
        stage.setScene(scene);
    }

    public String getNodeId() {
        return nodeId;
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void show() {
        stage.show();
        stage.toFront();
    }

    public void close() {
        stage.close();
    }

    public void update(NodeInfo info, long referenceTimestampMs, List<ChaosEvent> allEvents) {
        if (info == null) {
            return;
        }
        String badgeHex = NodeCardView.colorHexForState(info.getState());
        stateBadge.setText(info.getState().name());
        stateBadge.setStyle("-fx-background-color: " + badgeHex + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 999;");

        pidValue.setText(info.getPid() > 0 ? String.valueOf(info.getPid()) : "—");
        ipValue.setText(info.getIpAddress());
        lastHbValue.setText(TimeFormatter.formatTimestamp(info.getLastHeartbeatTimestampMs()));
        elapsedValue.setText(formatElapsedSinceHeartbeat(info.getLastHeartbeatTimestampMs(), referenceTimestampMs));
        seqValue.setText(info.getLastSequenceNumber() > 0 ? "#" + info.getLastSequenceNumber() : "—");
        totalHbValue.setText(String.valueOf(info.getTotalHeartbeatsReceived()));
        failuresValue.setText(String.valueOf(info.getFailureCount()));
        availabilityValue.setText(info.getAvailabilityPercent() >= 0.0
                ? String.format(Locale.ROOT, "%.1f %%", info.getAvailabilityPercent())
                : "—");
        detectionValue.setText(TimeFormatter.formatDurationMs(info.getLastDetectionDurationMs()));
        latencyValue.setText(info.getLatencyMs() >= 0.0
                ? String.format(Locale.ROOT, "%.1f ms", info.getLatencyMs())
                : "—");
        lossAndMissingValue.setText(String.format(Locale.ROOT, "%.1f %% (%d manquants)",
                info.getPacketLossRatePercent(), info.getMissingHeartbeatCount()));
        mlRiskValue.setText(info.getRiskLevel()
                + (info.getAnomalyScore() >= 0.0 ? String.format(Locale.ROOT, " (IF=%.3f)", info.getAnomalyScore()) : " (LEARNING)")
                + " • " + info.getActiveTaskCount() + " tâche(s)");

        String cpuTxt = info.getCpuUsagePercent() >= 0.0
                ? String.format(Locale.ROOT, "%.1f%%", info.getCpuUsagePercent()) : "Indisp.";
        String memTxt = info.getMemoryUsagePercent() >= 0.0
                ? String.format(Locale.ROOT, "%.1f%%", info.getMemoryUsagePercent()) : "Indisp.";
        cpuMemValue.setText("CPU " + cpuTxt + " | RAM " + memTxt);

        if (info.isNetworkPartitioned()) {
            runtimeModeValue.setText("Processus actif • Perte réseau / Partition");
            runtimeModeValue.setStyle("-fx-text-fill: #f59e0b; -fx-font-weight: bold;");
        } else if (info.isProcessRunning()) {
            runtimeModeValue.setText("Processus JVM actif");
            runtimeModeValue.setStyle("-fx-text-fill: #22c55e; -fx-font-weight: bold;");
        } else {
            runtimeModeValue.setText("Processus arrêté");
            runtimeModeValue.setStyle("-fx-text-fill: #94a3b8;");
        }

        if (allEvents != null) {
            nodeEvents.clear();
            for (ChaosEvent ev : allEvents) {
                if (nodeId.equals(ev.getNodeId())) {
                    nodeEvents.add(String.format("%s  %-18s  %s",
                            TimeFormatter.formatTimestamp(ev.getTimestampMs()),
                            ev.getType().name(),
                            ev.getMessage()));
                }
            }
        }
    }

    public static String formatElapsedSinceHeartbeat(long lastHeartbeatMs, long referenceNowMs) {
        if (lastHeartbeatMs <= 0L) {
            return "—";
        }
        long elapsed = Math.max(0L, referenceNowMs - lastHeartbeatMs);
        if (elapsed < 1000L) {
            return elapsed + " ms";
        }
        return String.format(Locale.ROOT, "%.1f s", elapsed / 1000.0);
    }

    private static void addRow(GridPane grid, int row, int colGroup, String labelText, Label valueLabel) {
        int col = colGroup * 2;
        Label key = new Label(labelText + " :");
        key.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 12px;");
        valueLabel.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 12.5px; -fx-font-weight: bold;");
        grid.add(key, col, row);
        grid.add(valueLabel, col + 1, row);
    }

    public interface NodeActionHandler {
        void onViewDetails(String nodeId);
        void onStopNode(String nodeId);
        void onRestartNode(String nodeId);
        void onSimulateFailure(String nodeId);
        void onSimulateNetworkLoss(String nodeId);
        void onRestoreNode(String nodeId);
    }
}
