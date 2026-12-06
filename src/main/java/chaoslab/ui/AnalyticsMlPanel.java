package chaoslab.ui;

import chaoslab.api.dto.ClusterAnalyticsDto;
import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.IsolationForestDetector;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.util.ChaosConfig;
import chaoslab.util.TimeFormatter;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;

/**
 * Vue Advanced Analytics & ML : MTTD/MTTR, perte paquets, Isolation Forest (Smile)
 * et évaluation transparente du risque par nœud.
 */
public final class AnalyticsMlPanel extends VBox {

    private final Label mttdVal = new Label("—");
    private final Label mttrVal = new Label("—");
    private final Label lossRateVal = new Label("0.0 %");
    private final Label anomalyCountVal = new Label("0");
    private final Label mlStatusLabel = new Label("Modèle Isolation Forest : en attente...");
    private final Label evalSummaryLabel = new Label("");

    private final Button trainRealBtn = new Button("Entraîner sur observations réelles");
    private final Button trainDemoBtn = new Button("Amorcer sur jeu synthétique (Démo)");
    private final Button evaluateBtn = new Button("Évaluer (Benchmark synthétique)");

    private final XYChart.Series<String, Number> riskBarSeries = new XYChart.Series<>();
    private final XYChart.Series<String, Number> anomalyScoreBarSeries = new XYChart.Series<>();
    private final ObservableList<String> detailsItems = FXCollections.observableArrayList();

    public AnalyticsMlPanel(
            Runnable onTrainReal,
            Runnable onTrainDemo,
            Runnable onEvaluate) {
        setSpacing(12);

        HBox kpis = new HBox(12,
                createKpi("MTTD (Détection moy.)", mttdVal, "#38bdf8"),
                createKpi("MTTR (Récupération moy.)", mttrVal, "#22c55e"),
                createKpi("Taux perte UDP", lossRateVal, "#f59e0b"),
                createKpi("Anomalies ML actives", anomalyCountVal, "#ef4444")
        );

        VBox mlBox = new VBox(10);
        mlBox.getStyleClass().add("dark-panel");
        mlBox.setPadding(new Insets(14));
        Label mlTitle = new Label("Moteur Machine Learning — Smile Isolation Forest (Java 17)");
        mlTitle.getStyleClass().add("section-title");
        mlStatusLabel.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 12.5px;");
        mlStatusLabel.setWrapText(true);
        evalSummaryLabel.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 12px;");
        evalSummaryLabel.setWrapText(true);

        trainRealBtn.getStyleClass().add("btn-primary");
        trainDemoBtn.getStyleClass().add("btn-warning");
        evaluateBtn.getStyleClass().add("btn-secondary");

        trainRealBtn.setOnAction(e -> {
            if (onTrainReal != null) {
                onTrainReal.run();
            }
        });
        trainDemoBtn.setOnAction(e -> {
            if (onTrainDemo != null) {
                onTrainDemo.run();
            }
        });
        evaluateBtn.setOnAction(e -> {
            if (onEvaluate != null) {
                onEvaluate.run();
            }
        });

        HBox mlActions = new HBox(10, trainRealBtn, trainDemoBtn, evaluateBtn);
        mlActions.setAlignment(Pos.CENTER_LEFT);
        mlBox.getChildren().addAll(mlTitle, mlStatusLabel, mlActions, evalSummaryLabel);

        // Charts: Risk Distribution & Anomaly Score
        CategoryAxis rx = new CategoryAxis();
        NumberAxis ry = new NumberAxis(0, 100, 20);
        ry.setLabel("Score / 100");
        BarChart<String, Number> riskChart = new BarChart<>(rx, ry);
        riskChart.setTitle("Distribution du Risque par Nœud (0 - 100)");
        riskChart.setAnimated(false);
        riskChart.setLegendVisible(false);
        riskChart.setPrefHeight(230);
        for (String id : ChaosConfig.NODE_IDS) {
            riskBarSeries.getData().add(new XYChart.Data<>(id, 0));
        }
        riskChart.getData().add(riskBarSeries);

        CategoryAxis ax = new CategoryAxis();
        NumberAxis ay = new NumberAxis(0, 1.0, 0.2);
        ay.setLabel("Score IF");
        BarChart<String, Number> anomalyChart = new BarChart<>(ax, ay);
        anomalyChart.setTitle("Score d'Anomalie Isolation Forest par Nœud");
        anomalyChart.setAnimated(false);
        anomalyChart.setLegendVisible(false);
        anomalyChart.setPrefHeight(230);
        for (String id : ChaosConfig.NODE_IDS) {
            anomalyScoreBarSeries.getData().add(new XYChart.Data<>(id, 0.0));
        }
        anomalyChart.getData().add(anomalyScoreBarSeries);

        HBox chartsRow = new HBox(12, riskChart, anomalyChart);
        HBox.setHgrow(riskChart, Priority.ALWAYS);
        HBox.setHgrow(anomalyChart, Priority.ALWAYS);

        VBox listBox = new VBox(8);
        listBox.getStyleClass().add("dark-panel");
        listBox.setPadding(new Insets(14));
        Label detTitle = new Label("Explications des scores de risque et anomalies par nœud");
        detTitle.getStyleClass().add("section-title");
        ListView<String> detailsList = new ListView<>(detailsItems);
        detailsList.setPrefHeight(180);
        listBox.getChildren().addAll(detTitle, detailsList);

        VBox content = new VBox(12, kpis, mlBox, chartsRow, listBox);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
        setControlsConnected(false);
    }

    public void setControlsConnected(boolean connected) {
        trainRealBtn.setDisable(!connected);
        trainDemoBtn.setDisable(!connected);
        evaluateBtn.setDisable(!connected);
    }

    public void updateData(
            ClusterAnalyticsDto analytics,
            IsolationForestDetector.ModelStatus mlStatus,
            List<AnomalyDetectionResult> anomalies,
            List<NodeRiskAssessment> risks) {
        if (analytics != null) {
            mttdVal.setText(analytics.averageDetectionTimeMs() >= 0.0
                    ? TimeFormatter.formatDurationMs(Math.round(analytics.averageDetectionTimeMs())) : "—");
            mttrVal.setText(analytics.averageRecoveryTimeMs() >= 0.0
                    ? TimeFormatter.formatDurationMs(Math.round(analytics.averageRecoveryTimeMs())) : "—");
            lossRateVal.setText(String.format(Locale.ROOT, "%.1f %% (%d)",
                    analytics.heartbeatLossRatePercent(), analytics.totalMissingHeartbeats()));
            anomalyCountVal.setText(String.valueOf(analytics.totalAnomalies()));
        }

        if (mlStatus != null) {
            mlStatusLabel.setText(String.format(Locale.ROOT,
                    "État : %s | Version : %s | Source : %s | Échantillons réels : %d / %d | Seuil : %.2f",
                    mlStatus.trained() ? "ENTRAÎNÉ" : "EN APPRENTISSAGE",
                    mlStatus.modelVersion(),
                    mlStatus.trainingSource(),
                    mlStatus.realSamplesCollected(),
                    mlStatus.minRealSamplesRequired(),
                    mlStatus.anomalyThreshold()));
        }

        if (risks != null) {
            for (XYChart.Data<String, Number> bar : riskBarSeries.getData()) {
                risks.stream().filter(r -> r.nodeId().equals(bar.getXValue())).findFirst()
                        .ifPresent(r -> bar.setYValue(r.riskScore()));
            }
        }
        if (anomalies != null) {
            for (XYChart.Data<String, Number> bar : anomalyScoreBarSeries.getData()) {
                anomalies.stream().filter(a -> a.nodeId().equals(bar.getXValue())).findFirst()
                        .ifPresent(a -> bar.setYValue(a.anomalyScore() >= 0.0 ? a.anomalyScore() : 0.0));
            }
        }

        detailsItems.clear();
        if (risks != null) {
            for (NodeRiskAssessment risk : risks) {
                AnomalyDetectionResult anom = anomalies == null ? null : anomalies.stream()
                        .filter(a -> a.nodeId().equals(risk.nodeId()))
                        .findFirst()
                        .orElse(null);
                String verdict = anom != null ? anom.verdict() : "LEARNING";
                String scoreStr = (anom != null && anom.anomalyScore() >= 0.0)
                        ? String.format(Locale.ROOT, "%.3f", anom.anomalyScore()) : "LEARNING";
                detailsItems.add(String.format(Locale.ROOT,
                        "%-6s | Risque: %-8s (%.0f/100) | IF: %-7s (%s) | Confiance: %s | Facteurs: %s",
                        risk.nodeId(),
                        risk.riskLevel(),
                        risk.riskScore(),
                        verdict,
                        scoreStr,
                        risk.modelConfidence(),
                        String.join(", ", risk.factors())));
            }
        }
    }

    public void showEvaluationReport(IsolationForestDetector.ModelEvaluationReport report) {
        if (report == null) {
            return;
        }
        evalSummaryLabel.setText(String.format(Locale.ROOT,
                "Évaluation (%s / %s, n=%d) : Precision=%.2f, Recall=%.2f, F1=%.2f, Accuracy=%.2f | TP=%d FP=%d TN=%d FN=%d — %s",
                report.modelVersion(), report.trainingSource(), report.totalSamples(),
                report.precision(), report.recall(), report.f1Score(), report.accuracy(),
                report.truePositives(), report.falsePositives(), report.trueNegatives(), report.falseNegatives(),
                report.disclaimer()));
    }

    private static VBox createKpi(String title, Label valueLabel, String accentHex) {
        VBox box = new VBox(4);
        box.getStyleClass().add("kpi-card");
        box.setPadding(new Insets(12));
        HBox.setHgrow(box, Priority.ALWAYS);
        Label t = new Label(title);
        t.getStyleClass().add("kpi-title");
        valueLabel.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: " + accentHex + ";");
        box.getChildren().addAll(t, valueLabel);
        return box;
    }
}
