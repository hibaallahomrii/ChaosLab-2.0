package chaoslab.ui;

import chaoslab.api.dto.ClusterAnalyticsDto;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.persistence.IncidentRecord;
import chaoslab.util.ChaosConfig;
import chaoslab.util.TimeFormatter;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Vue Monitoring enrichie avec graphiques JavaFX temps réel (fenêtre glissante <= 40 points)
 * et historique persistant des incidents.
 */
public final class MonitoringChartsPanel extends VBox {

    private static final int MAX_POINTS = 40;
    private static final long MIN_CHART_UPDATE_MS = 1000L;

    private final Label availabilityLabel = new Label("—");
    private final Label totalHbLabel = new Label("0");
    private final Label totalFailuresLabel = new Label("0");
    private final Label avgLatencyLabel = new Label("—");

    private final Map<String, XYChart.Series<String, Number>> latencySeries = new HashMap<>();
    private final Map<String, XYChart.Series<String, Number>> heartbeatRateSeries = new HashMap<>();
    private final XYChart.Series<String, Number> clusterAvailabilitySeries = new XYChart.Series<>();
    private final XYChart.Series<String, Number> failureBarSeries = new XYChart.Series<>();

    private final Map<String, Long> previousHbCounts = new HashMap<>();
    private final ObservableList<String> incidentItems = FXCollections.observableArrayList();
    private final Map<String, Label> nodeSummaryLabels = new HashMap<>();

    private long lastChartTickMs = 0L;

    public MonitoringChartsPanel() {
        setSpacing(12);

        HBox summaryCards = new HBox(12,
                createStatCard("Disponibilité cluster", availabilityLabel, "#22c55e"),
                createStatCard("Total heartbeats UDP", totalHbLabel, "#38bdf8"),
                createStatCard("Latence moyenne UDP", avgLatencyLabel, "#a855f7"),
                createStatCard("Total pannes détectées", totalFailuresLabel, "#ef4444")
        );

        // 1. Latency Over Time
        CategoryAxis latX = new CategoryAxis();
        NumberAxis latY = new NumberAxis();
        latY.setLabel("ms");
        LineChart<String, Number> latencyChart = new LineChart<>(latX, latY);
        latencyChart.setTitle("Latence UDP temps réel par nœud (ms)");
        latencyChart.setAnimated(false);
        latencyChart.setCreateSymbols(false);
        latencyChart.setPrefHeight(240);
        for (String nodeId : ChaosConfig.NODE_IDS) {
            XYChart.Series<String, Number> s = new XYChart.Series<>();
            s.setName(nodeId);
            latencySeries.put(nodeId, s);
            latencyChart.getData().add(s);
        }

        // 2. Heartbeat Frequency
        CategoryAxis hbX = new CategoryAxis();
        NumberAxis hbY = new NumberAxis();
        hbY.setLabel("HB / tick");
        LineChart<String, Number> hbChart = new LineChart<>(hbX, hbY);
        hbChart.setTitle("Fréquence des heartbeats reçus par intervalle");
        hbChart.setAnimated(false);
        hbChart.setCreateSymbols(false);
        hbChart.setPrefHeight(240);
        for (String nodeId : ChaosConfig.NODE_IDS) {
            XYChart.Series<String, Number> s = new XYChart.Series<>();
            s.setName(nodeId);
            heartbeatRateSeries.put(nodeId, s);
            hbChart.getData().add(s);
        }

        // 3. Node Availability Over Time
        CategoryAxis avX = new CategoryAxis();
        NumberAxis avY = new NumberAxis(0, 105, 20);
        avY.setLabel("%");
        AreaChart<String, Number> availChart = new AreaChart<>(avX, avY);
        availChart.setTitle("Disponibilité moyenne du cluster (%)");
        availChart.setAnimated(false);
        availChart.setCreateSymbols(false);
        availChart.setLegendVisible(false);
        availChart.setPrefHeight(220);
        clusterAvailabilitySeries.setName("Disponibilité");
        availChart.getData().add(clusterAvailabilitySeries);

        // 4. Failure History per Node
        CategoryAxis failX = new CategoryAxis();
        NumberAxis failY = new NumberAxis();
        failY.setLabel("Pannes");
        BarChart<String, Number> failChart = new BarChart<>(failX, failY);
        failChart.setTitle("Cumul des pannes par nœud");
        failChart.setAnimated(false);
        failChart.setLegendVisible(false);
        failChart.setPrefHeight(220);
        failureBarSeries.setName("Pannes");
        for (String nodeId : ChaosConfig.NODE_IDS) {
            failureBarSeries.getData().add(new XYChart.Data<>(nodeId, 0));
        }
        failChart.getData().add(failureBarSeries);

        GridPane chartsGrid = new GridPane();
        chartsGrid.setHgap(12);
        chartsGrid.setVgap(12);
        GridPane.setHgrow(latencyChart, Priority.ALWAYS);
        GridPane.setHgrow(hbChart, Priority.ALWAYS);
        GridPane.setHgrow(availChart, Priority.ALWAYS);
        GridPane.setHgrow(failChart, Priority.ALWAYS);
        chartsGrid.add(latencyChart, 0, 0);
        chartsGrid.add(hbChart, 1, 0);
        chartsGrid.add(availChart, 0, 1);
        chartsGrid.add(failChart, 1, 1);

        // Per-node compact table + SQLite incidents list
        VBox nodeTableBox = new VBox(6);
        nodeTableBox.getStyleClass().add("dark-panel");
        nodeTableBox.setPadding(new Insets(12));
        Label tableTitle = new Label("Télémétrie instantanée par nœud");
        tableTitle.getStyleClass().add("section-title");
        nodeTableBox.getChildren().add(tableTitle);
        for (String nodeId : ChaosConfig.NODE_IDS) {
            Label line = new Label(nodeId + " : en attente de données...");
            line.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace; -fx-font-size: 12px; -fx-text-fill: #cbd5e1;");
            nodeSummaryLabels.put(nodeId, line);
            nodeTableBox.getChildren().add(line);
        }

        VBox incidentsBox = new VBox(6);
        incidentsBox.getStyleClass().add("dark-panel");
        incidentsBox.setPadding(new Insets(12));
        Label incTitle = new Label("Historique persistant des incidents (SQLite)");
        incTitle.getStyleClass().add("section-title");
        ListView<String> incidentsList = new ListView<>(incidentItems);
        incidentsList.setPrefHeight(160);
        incidentsBox.getChildren().addAll(incTitle, incidentsList);

        VBox content = new VBox(12, summaryCards, chartsGrid, nodeTableBox, incidentsBox);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
    }

    public void updateFromSnapshot(List<NodeInfo> nodes, ClusterAnalyticsDto analytics, List<IncidentRecord> incidents) {
        if (nodes == null) {
            return;
        }
        long now = System.currentTimeMillis();

        int totalFailures = 0;
        long totalHb = 0L;
        double availSum = 0.0;
        int availCount = 0;
        double latSum = 0.0;
        int latCount = 0;

        for (NodeInfo info : nodes) {
            totalFailures += info.getFailureCount();
            totalHb += info.getTotalHeartbeatsReceived();
            if (info.getAvailabilityPercent() >= 0.0) {
                availSum += info.getAvailabilityPercent();
                availCount++;
            }
            if (info.getLatencyMs() >= 0.0) {
                latSum += info.getLatencyMs();
                latCount++;
            }
            Label line = nodeSummaryLabels.get(info.getNodeId());
            if (line != null) {
                line.setText(String.format(Locale.ROOT,
                        "%-6s | %-10s | PID:%-6s | Lat:%-7s | Perte:%-5.1f%% | HB:%-6d | Pannes:%-2d | Dispo:%s",
                        info.getNodeId(),
                        info.getState().name(),
                        info.getPid() > 0 ? String.valueOf(info.getPid()) : "—",
                        info.getLatencyMs() >= 0 ? String.format(Locale.ROOT, "%.0fms", info.getLatencyMs()) : "—",
                        info.getPacketLossRatePercent(),
                        info.getTotalHeartbeatsReceived(),
                        info.getFailureCount(),
                        info.getAvailabilityPercent() >= 0.0 ? String.format(Locale.ROOT, "%.1f%%", info.getAvailabilityPercent()) : "—"));
            }
        }

        double avgAvail = availCount > 0 ? (availSum / availCount) : -1.0;
        double avgLat = latCount > 0 ? (latSum / latCount) : -1.0;

        availabilityLabel.setText(avgAvail >= 0.0 ? String.format(Locale.ROOT, "%.1f %%", avgAvail) : "—");
        totalHbLabel.setText(String.valueOf(totalHb));
        totalFailuresLabel.setText(String.valueOf(totalFailures));
        avgLatencyLabel.setText(avgLat >= 0.0 ? String.format(Locale.ROOT, "%.1f ms", avgLat) : "—");

        if (incidents != null) {
            incidentItems.clear();
            for (IncidentRecord inc : incidents) {
                String det = inc.detectionDurationMs() >= 0 ? " [détection: " + inc.detectionDurationMs() + "ms]" : "";
                String rec = inc.recoveryDurationMs() >= 0 ? " [MTTR: " + inc.recoveryDurationMs() + "ms]" : "";
                incidentItems.add(String.format("%s [%-6s] %-16s %s%s%s",
                        TimeFormatter.formatTimestamp(inc.timestampMs()),
                        inc.nodeId(),
                        inc.eventType(),
                        inc.message(),
                        det,
                        rec));
            }
        }

        // Throttle des graphiques à 1 Hz pour garder l'UI fluide
        if (now - lastChartTickMs < MIN_CHART_UPDATE_MS) {
            return;
        }
        lastChartTickMs = now;
        String timeLabel = TimeFormatter.formatTimestamp(now);

        for (NodeInfo info : nodes) {
            String nodeId = info.getNodeId();
            XYChart.Series<String, Number> latS = latencySeries.get(nodeId);
            if (latS != null && info.getLatencyMs() >= 0.0 && info.getState() != NodeState.STOPPED) {
                appendCapped(latS, timeLabel, info.getLatencyMs());
            }

            XYChart.Series<String, Number> hbS = heartbeatRateSeries.get(nodeId);
            if (hbS != null) {
                long prev = previousHbCounts.getOrDefault(nodeId, info.getTotalHeartbeatsReceived());
                long delta = Math.max(0L, info.getTotalHeartbeatsReceived() - prev);
                previousHbCounts.put(nodeId, info.getTotalHeartbeatsReceived());
                appendCapped(hbS, timeLabel, delta);
            }
        }

        if (avgAvail >= 0.0) {
            appendCapped(clusterAvailabilitySeries, timeLabel, avgAvail);
        }

        for (XYChart.Data<String, Number> bar : failureBarSeries.getData()) {
            for (NodeInfo info : nodes) {
                if (info.getNodeId().equals(bar.getXValue())) {
                    bar.setYValue(info.getFailureCount());
                    break;
                }
            }
        }
    }

    private static void appendCapped(XYChart.Series<String, Number> series, String x, Number y) {
        ObservableList<XYChart.Data<String, Number>> data = series.getData();
        data.add(new XYChart.Data<>(x, y));
        while (data.size() > MAX_POINTS) {
            data.remove(0);
        }
    }

    private static VBox createStatCard(String title, Label valueLabel, String accentHex) {
        VBox box = new VBox(4);
        box.getStyleClass().add("kpi-card");
        box.setPadding(new Insets(12));
        HBox.setHgrow(box, Priority.ALWAYS);
        Label t = new Label(title);
        t.getStyleClass().add("kpi-title");
        valueLabel.setStyle("-fx-font-size: 21px; -fx-font-weight: bold; -fx-text-fill: " + accentHex + ";");
        box.getChildren().addAll(t, valueLabel);
        return box;
    }
}
