package chaoslab.ui;

import chaoslab.ai.AIRecommendation;
import chaoslab.ai.ChaosLabAIAssistant;
import chaoslab.api.dto.ClusterAnalyticsDto;
import chaoslab.jms.JmsEventSubscriber;
import chaoslab.ml.AnomalyDetectionResult;
import chaoslab.ml.IsolationForestDetector;
import chaoslab.ml.NodeRiskAssessment;
import chaoslab.model.ChaosEvent;
import chaoslab.model.CoordinatorSnapshot;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.persistence.IncidentRecord;
import chaoslab.rmi.CoordinatorService;
import chaoslab.security.RmiSslSocketFactoryProvider;
import chaoslab.security.SecurityConfig;
import chaoslab.simulation.ChaosExperimentConfig;
import chaoslab.simulation.ChaosExperimentRun;
import chaoslab.simulation.ChaosExperimentType;
import chaoslab.task.DistributedTask;
import chaoslab.task.TaskManagementService;
import chaoslab.task.TaskType;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;
import chaoslab.util.TimeFormatter;
import javafx.animation.FadeTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Contrôleur principal de l'interface graphique JavaFX ChaosLab 2.0 (11 vues).
 * Communique exclusivement avec le coordinateur via Java RMI (avec TLS optionnel)
 * et reçoit les événements temps réel via ActiveMQ JMS.
 */
public final class ChaosLabController implements NodeDetailsDialog.NodeActionHandler {

    private static final int MAX_LOG_ITEMS = 250;

    private final BorderPane root = new BorderPane();
    private final SidebarNav sidebarNav;
    private final TopStatusBar topStatusBar = new TopStatusBar();
    private final StackPane contentContainer = new StackPane();
    private final Map<UiViewId, Node> views = new EnumMap<>(UiViewId.class);

    // Dashboard KPIs
    private final KpiCardView kpiTotalNodes = new KpiCardView("Total Nodes", "Cluster configuré", "#38bdf8");
    private final KpiCardView kpiActiveNodes = new KpiCardView("Active Nodes", "Heartbeats valides", "#22c55e");
    private final KpiCardView kpiFailedNodes = new KpiCardView("Failed Nodes", "Hors seuil critique", "#ef4444");
    private final KpiCardView kpiSuspectNodes = new KpiCardView("Suspected Nodes", "Délai dépassé", "#f59e0b");
    private final KpiCardView kpiRecoveringNodes = new KpiCardView("Recovery Nodes", "Reprise en cours", "#3b82f6");
    private final KpiCardView kpiTotalFailures = new KpiCardView("Total Failures", "Pannes détectées", "#f43f5e");

    private final KpiCardView kpiAvailability = new KpiCardView("Disponibilité", "Moyenne cluster", "#10b981");
    private final KpiCardView kpiMttdMttr = new KpiCardView("MTTD / MTTR", "Détection / Reprise", "#06b6d4");
    private final KpiCardView kpiAnomalies = new KpiCardView("Anomalies ML", "Isolation Forest", "#f97316");
    private final KpiCardView kpiReassigned = new KpiCardView("Tâches Réaffectées", "Tolérance pannes", "#a855f7");

    // Node cards & management rows & open detail dialogs
    private final Map<String, NodeCardView> nodeCards = new HashMap<>();
    private final Map<String, NodeManagementRow> managementRows = new HashMap<>();
    private final Map<String, NodeDetailsDialog> openDialogs = new HashMap<>();

    // Topology & summary
    private final NetworkTopologyPane topologyPane = new NetworkTopologyPane();
    private final Label topoSelectedInfo = new Label("Sélectionnez un nœud sur le Dashboard ou la topologie.");

    // Specialized ChaosLab 2.0 panels
    private final MonitoringChartsPanel monitoringChartsPanel = new MonitoringChartsPanel();
    private final AnalyticsMlPanel analyticsMlPanel;
    private final TasksPanel tasksPanel;
    private final AiAssistantPanel aiAssistantPanel;
    private final SecurityPanel securityPanel = new SecurityPanel();

    // Events
    private final ObservableList<String> eventLogItems = FXCollections.observableArrayList();
    private final FilteredList<String> filteredEvents = new FilteredList<>(eventLogItems, s -> true);
    private final Set<String> seenEventKeys = new HashSet<>();

    // Settings inputs
    private final TextField intervalField = new TextField(String.valueOf(FailureDetectorConfig.DEFAULT_HEARTBEAT_INTERVAL_MS));
    private final TextField suspectField = new TextField(String.valueOf(FailureDetectorConfig.DEFAULT_SUSPECT_THRESHOLD_MS));
    private final TextField failedField = new TextField(String.valueOf(FailureDetectorConfig.DEFAULT_FAILED_THRESHOLD_MS));
    private final Button applyConfigBtn = new Button("Appliquer seuils via RMI");
    private final Label settingsFeedbackLabel = new Label();

    // Experiments controls (ComboBox corrigé + scénarios avancés Chaos 2.0)
    private final ComboBox<String> expNodeBox = new ComboBox<>(FXCollections.observableArrayList(ChaosConfig.NODE_IDS));
    private final Label expSelectionStatusLabel = new Label("Sélectionnez un nœud cible pour activer les scénarios");
    private final Button expCrashBtn = new Button("Exécuter Scénario 1 : Arrêt Processus");
    private final Button expNetLossBtn = new Button("Exécuter Scénario 2 : Perte Réseau");
    private final Button expRestoreBtn = new Button("Restaurer le nœud");

    private final ComboBox<ChaosExperimentType> advTypeBox = new ComboBox<>(
            FXCollections.observableArrayList(ChaosExperimentType.values()));
    private final TextField advDelayStartField = new TextField("0");
    private final TextField advDurationField = new TextField("6000");
    private final TextField advNetDelayField = new TextField("750");
    private final TextField advLossPctField = new TextField("45");
    private final TextField advRepsField = new TextField("2");
    private final TextField advPartGroupField = new TextField("PARTITION-B");
    private final CheckBox advAutoRestoreCheck = new CheckBox("Restauration automatique");
    private final Button advStartBtn = new Button("Lancer expérience planifiée");
    private final Button emergencyStopBtn = new Button("⛔ ARRÊT D'URGENCE CHAOS");
    private final ObservableList<String> expHistoryItems = FXCollections.observableArrayList();

    private final ExecutorService actionExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ui-rmi-actions");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ui-rmi-poller");
        t.setDaemon(true);
        return t;
    });

    private final Object connectionLock = new Object();
    private volatile CoordinatorService coordinatorService;
    private volatile CoordinatorSnapshot latestSnapshot;
    private JmsEventSubscriber jmsSubscriber;
    private String selectedNodeId = "Node-3";
    private boolean configPopulatedFromServer = false;
    private boolean rmiConnected = false;
    private int pollTickCounter = 0;
    private int consecutivePollErrors = 0;

    public ChaosLabController() {
        this.sidebarNav = new SidebarNav(this::switchView);
        this.topologyPane.setOnNodeSelect(this::selectNode);

        this.analyticsMlPanel = new AnalyticsMlPanel(
                () -> handleTrainMl(false),
                () -> handleTrainMl(true),
                this::handleEvaluateMl
        );

        this.tasksPanel = new TasksPanel(
                this::handleSubmitTask,
                this::handleSubmitDemoTaskBatch,
                this::handleCancelTask
        );

        this.aiAssistantPanel = new AiAssistantPanel(
                this::handleAskAi,
                this::handleRefreshAiRecommendations,
                recId -> handleAiDecision(recId, true),
                recId -> handleAiDecision(recId, false)
        );

        buildLayout();
        wireGlobalActions();
        selectNode("Node-3");
        updateConnectionUiState(false, false, 0, false);
    }

    private void handleTrainMl(boolean syntheticDemo) {
        String label = syntheticDemo ? "Amorçage ML (jeu synthétique démo)" : "Entraînement ML (réel)";
        runRmiAction(label, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                var status = svc.trainMlModel(syntheticDemo);
                String msg = syntheticDemo
                        ? "Modèle ML amorcé (démo synthétique) : " + status.modelVersion()
                        : "Modèle ML (réel) : " + status.modelVersion()
                                + " (" + status.realSamplesCollected() + " échantillons)";
                Platform.runLater(() -> appendLocalLog(msg));
            }
        });
    }

    private void handleEvaluateMl() {
        runRmiAction("Évaluation ML (benchmark synthétique)", () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                var report = svc.evaluateMlModel();
                Platform.runLater(() -> analyticsMlPanel.showEvaluationReport(report));
            }
        });
    }

    private void handleSubmitTask(String name, TaskType type, String prefNode, int steps, String dedup) {
        runRmiAction("Soumission tâche " + name, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                DistributedTask t = svc.submitTask(name, type, prefNode, steps, dedup);
                Platform.runLater(() -> appendLocalLog("Tâche soumise : " + t.taskId() + " -> " + t.assignedNodeId()));
            }
        });
    }

    private void handleSubmitDemoTaskBatch() {
        runRmiAction("Soumission lot démo", () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                List<DistributedTask> created = svc.submitDemoTaskBatch();
                Platform.runLater(() -> appendLocalLog("Lot démo soumis : " + created.size() + " tâche(s)"));
            }
        });
    }

    private void handleCancelTask(String taskId) {
        runRmiAction("Annulation tâche " + taskId, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.cancelTask(taskId);
            }
        });
    }

    private void handleAskAi(String question) {
        runRmiAction("Question Assistant IA", () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.askAiAssistant(question);
                List<ChaosLabAIAssistant.ChatMessage> hist = svc.getAiHistory();
                List<AIRecommendation> recs = svc.getAiRecommendations(false);
                Platform.runLater(() -> {
                    aiAssistantPanel.updateConversation(hist);
                    aiAssistantPanel.updateRecommendations(recs);
                });
            }
        });
    }

    private void handleRefreshAiRecommendations() {
        runRmiAction("Actualisation recommandations IA", () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                List<AIRecommendation> recs = svc.getAiRecommendations(true);
                Platform.runLater(() -> aiAssistantPanel.updateRecommendations(recs));
            }
        });
    }

    private void handleAiDecision(String recId, boolean accept) {
        String label = (accept ? "Approbation recommandation " : "Refus recommandation ") + recId;
        runRmiAction(label, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                AIRecommendation res = accept
                        ? svc.acceptAiRecommendation(recId)
                        : svc.rejectAiRecommendation(recId);
                List<AIRecommendation> recs = svc.getAiRecommendations(false);
                String logMsg = accept
                        ? "Recommandation " + res.id() + " -> " + res.status()
                        : "Recommandation " + res.id() + " refusée par l'opérateur";
                Platform.runLater(() -> {
                    appendLocalLog(logMsg);
                    aiAssistantPanel.updateRecommendations(recs);
                });
            }
        });
    }

    public Parent getRoot() {
        return root;
    }

    public void start() {
        connectAsync();
        poller.scheduleWithFixedDelay(this::pollCoordinatorTick, 500L, 450L, TimeUnit.MILLISECONDS);
    }

    public void shutdown() {
        topStatusBar.stopClock();
        poller.shutdownNow();
        actionExecutor.shutdownNow();
        openDialogs.values().forEach(NodeDetailsDialog::close);
        if (jmsSubscriber != null) {
            jmsSubscriber.close();
        }
    }

    private void buildLayout() {
        root.setLeft(sidebarNav);

        VBox mainColumn = new VBox(topStatusBar, contentContainer);
        VBox.setVgrow(contentContainer, Priority.ALWAYS);
        contentContainer.setPadding(new Insets(14));
        root.setCenter(mainColumn);

        views.put(UiViewId.DASHBOARD, buildDashboardView());
        views.put(UiViewId.TOPOLOGY, buildTopologyView());
        views.put(UiViewId.NODES, buildNodesManagementView());
        views.put(UiViewId.EXPERIMENTS, buildExperimentsView());
        views.put(UiViewId.MONITORING, monitoringChartsPanel);
        views.put(UiViewId.ANALYTICS, analyticsMlPanel);
        views.put(UiViewId.TASKS, tasksPanel);
        views.put(UiViewId.AI_ASSISTANT, aiAssistantPanel);
        views.put(UiViewId.EVENT_LOGS, buildEventLogsView());
        views.put(UiViewId.SECURITY, securityPanel);
        views.put(UiViewId.SETTINGS, buildSettingsView());

        contentContainer.getChildren().setAll(views.get(UiViewId.DASHBOARD));
    }

    private Node buildDashboardView() {
        HBox kpiRow1 = new HBox(10,
                kpiTotalNodes,
                kpiActiveNodes,
                kpiFailedNodes,
                kpiSuspectNodes,
                kpiRecoveringNodes,
                kpiTotalFailures
        );

        HBox kpiRow2 = new HBox(10,
                kpiAvailability,
                kpiMttdMttr,
                kpiAnomalies,
                kpiReassigned
        );

        Label nodesHeading = new Label("Nœuds du cluster (Node-1 à Node-5)");
        nodesHeading.getStyleClass().add("section-title");

        FlowPane cardsPane = new FlowPane(12, 12);
        for (String nodeId : ChaosConfig.NODE_IDS) {
            NodeCardView card = new NodeCardView(nodeId, () -> selectNode(nodeId), this);
            nodeCards.put(nodeId, card);
            cardsPane.getChildren().add(card);
        }

        ScrollPane cardsScroll = new ScrollPane(cardsPane);
        cardsScroll.setFitToWidth(true);
        cardsScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(cardsScroll, Priority.ALWAYS);

        Label feedHeading = new Label("Flux d'événements temps réel (JMS / RMI / ML / Tâches / Chaos)");
        feedHeading.getStyleClass().add("section-title");
        ListView<String> compactFeed = new ListView<>(eventLogItems);
        compactFeed.setPrefHeight(135);
        compactFeed.setMinHeight(110);

        VBox feedBox = new VBox(6, feedHeading, compactFeed);
        feedBox.getStyleClass().add("dark-panel");
        feedBox.setPadding(new Insets(10));

        return new VBox(10, kpiRow1, kpiRow2, nodesHeading, cardsScroll, feedBox);
    }

    private Node buildTopologyView() {
        VBox topoPanel = new VBox(10);
        topoPanel.getStyleClass().add("dark-panel");
        topoPanel.setPadding(new Insets(14));
        Label title = new Label("Topologie du réseau distribué (cliquez sur un nœud pour l'inspecter)");
        title.getStyleClass().add("section-title");
        VBox.setVgrow(topologyPane, Priority.ALWAYS);
        topoPanel.getChildren().addAll(title, topologyPane);
        HBox.setHgrow(topoPanel, Priority.ALWAYS);

        VBox sideInspector = new VBox(12);
        sideInspector.getStyleClass().add("dark-panel");
        sideInspector.setPadding(new Insets(14));
        sideInspector.setPrefWidth(295);
        sideInspector.setMinWidth(275);

        Label inspTitle = new Label("Nœud sélectionné");
        inspTitle.getStyleClass().add("section-title");
        topoSelectedInfo.setWrapText(true);
        topoSelectedInfo.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 12.5px;");

        Button detailsBtn = new Button("Voir les détails complets");
        detailsBtn.getStyleClass().add("btn-primary");
        detailsBtn.setMaxWidth(Double.MAX_VALUE);
        detailsBtn.setOnAction(e -> onViewDetails(selectedNodeId));

        Button crashBtn = new Button("Simuler panne (Processus)");
        crashBtn.getStyleClass().add("btn-danger");
        crashBtn.setMaxWidth(Double.MAX_VALUE);
        crashBtn.setOnAction(e -> onSimulateFailure(selectedNodeId));

        Button netBtn = new Button("Simuler perte réseau");
        netBtn.getStyleClass().add("btn-warning");
        netBtn.setMaxWidth(Double.MAX_VALUE);
        netBtn.setOnAction(e -> onSimulateNetworkLoss(selectedNodeId));

        Button restoreBtn = new Button("Restaurer le nœud");
        restoreBtn.getStyleClass().add("btn-success");
        restoreBtn.setMaxWidth(Double.MAX_VALUE);
        restoreBtn.setOnAction(e -> onRestoreNode(selectedNodeId));

        sideInspector.getChildren().addAll(inspTitle, topoSelectedInfo, detailsBtn, crashBtn, netBtn, restoreBtn);
        return new HBox(14, topoPanel, sideInspector);
    }

    private Node buildNodesManagementView() {
        Label heading = new Label("Gestion détaillée des cinq processus Java indépendants");
        heading.getStyleClass().add("section-title");
        Label hint = new Label("Chaque nœud peut être lancé automatiquement par le coordinateur ou manuellement via : java -cp target\\classes chaoslab.app.NodeMain <Node-X>");
        hint.getStyleClass().add("muted-text");
        hint.setWrapText(true);

        VBox rowsContainer = new VBox(10);
        for (String nodeId : ChaosConfig.NODE_IDS) {
            NodeManagementRow row = new NodeManagementRow(nodeId, this);
            managementRows.put(nodeId, row);
            rowsContainer.getChildren().add(row);
        }

        ScrollPane scroll = new ScrollPane(rowsContainer);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        return new VBox(12, heading, hint, scroll);
    }

    private Node buildExperimentsView() {
        VBox quickCard = new VBox(12);
        quickCard.getStyleClass().add("dark-panel");
        quickCard.setPadding(new Insets(16));

        Label title = new Label("Expériences Chaos Rapides & Planifiées (ChaosLab 2.0 via RMI)");
        title.getStyleClass().add("section-title");
        Label desc = new Label("Sélectionnez le nœud cible puis exécutez immédiatement les scénarios de base ou planifiez une expérience avancée (latence, perte UDP, partition, intermittence, répétition).");
        desc.getStyleClass().add("muted-text");
        desc.setWrapText(true);

        configureExperimentNodeComboBox();

        Label targetLabel = new Label("Nœud cible :");
        targetLabel.setMinWidth(Region.USE_PREF_SIZE);

        expSelectionStatusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #94a3b8;");
        expSelectionStatusLabel.setWrapText(true);

        HBox selectorRow = new HBox(12, targetLabel, expNodeBox, expSelectionStatusLabel);
        selectorRow.setAlignment(Pos.CENTER_LEFT);

        expCrashBtn.getStyleClass().add("btn-danger");
        expNetLossBtn.getStyleClass().add("btn-warning");
        expRestoreBtn.getStyleClass().add("btn-success");
        emergencyStopBtn.getStyleClass().add("btn-danger");
        emergencyStopBtn.setStyle("-fx-background-color: #991b1b; -fx-border-color: #f87171; -fx-border-radius: 7;");

        expCrashBtn.setOnAction(e -> executeExperimentForSelectedNode(this::onSimulateFailure));
        expNetLossBtn.setOnAction(e -> executeExperimentForSelectedNode(this::onSimulateNetworkLoss));
        expRestoreBtn.setOnAction(e -> executeExperimentForSelectedNode(this::onRestoreNode));
        emergencyStopBtn.setOnAction(e -> runRmiAction("Arrêt d'urgence Chaos", () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                int stopped = svc.emergencyStopChaos();
                Platform.runLater(() -> appendLocalLog("[URGENCE] Arrêt d'urgence Chaos exécuté (" + stopped + " expérience(s))"));
            }
        }));

        FlowPane quickActionsRow = new FlowPane(10, 10, expCrashBtn, expNetLossBtn, expRestoreBtn, emergencyStopBtn);
        quickActionsRow.setAlignment(Pos.CENTER_LEFT);

        quickCard.getChildren().addAll(title, desc, selectorRow, quickActionsRow);

        // Advanced Chaos Scheduler Panel
        VBox advCard = new VBox(10);
        advCard.getStyleClass().add("dark-panel");
        advCard.setPadding(new Insets(16));
        Label advTitle = new Label("Orchestration Avancée & Planification d'Expériences Chaos");
        advTitle.getStyleClass().add("section-title");

        advTypeBox.setValue(ChaosExperimentType.NETWORK_DELAY);
        advTypeBox.setPrefWidth(230);
        advDelayStartField.setPrefWidth(65);
        advDurationField.setPrefWidth(75);
        advNetDelayField.setPrefWidth(70);
        advLossPctField.setPrefWidth(60);
        advRepsField.setPrefWidth(55);
        advPartGroupField.setPrefWidth(115);
        advAutoRestoreCheck.setSelected(true);
        advStartBtn.getStyleClass().add("btn-primary");
        advStartBtn.setOnAction(e -> launchAdvancedChaosExperiment());

        FlowPane advParams1 = new FlowPane(10, 8,
                new Label("Scénario :"), advTypeBox,
                new Label("Délai départ (ms) :"), advDelayStartField,
                new Label("Durée (ms) :"), advDurationField
        );
        advParams1.setAlignment(Pos.CENTER_LEFT);

        FlowPane advParams2 = new FlowPane(10, 8,
                new Label("Latence injectée (ms) :"), advNetDelayField,
                new Label("Perte paquets (%) :"), advLossPctField,
                new Label("Répétitions :"), advRepsField,
                new Label("Partition :"), advPartGroupField,
                advAutoRestoreCheck
        );
        advParams2.setAlignment(Pos.CENTER_LEFT);

        advCard.getChildren().addAll(advTitle, advParams1, advParams2, advStartBtn);

        VBox historyCard = new VBox(8);
        historyCard.getStyleClass().add("dark-panel");
        historyCard.setPadding(new Insets(14));
        Label histTitle = new Label("Historique des expériences Chaos (SQLite)");
        histTitle.getStyleClass().add("section-title");
        ListView<String> expList = new ListView<>(expHistoryItems);
        expList.setPrefHeight(190);
        historyCard.getChildren().addAll(histTitle, expList);

        updateExperimentSelectionUi();

        VBox wrapper = new VBox(12, quickCard, advCard, historyCard);
        ScrollPane scroll = new ScrollPane(wrapper);
        scroll.setFitToWidth(true);
        return scroll;
    }

    private void launchAdvancedChaosExperiment() {
        String targetNode = getSelectedExperimentNode();
        if (targetNode == null) {
            appendLocalLog("[INFO] Sélectionnez d'abord un nœud cible dans la liste.");
            return;
        }
        ChaosExperimentConfig cfg = new ChaosExperimentConfig(
                advTypeBox.getValue(),
                targetNode,
                parseLongSafe(advDelayStartField.getText(), 0L),
                parseLongSafe(advDurationField.getText(), 6000L),
                parseLongSafe(advNetDelayField.getText(), 750L),
                (int) parseLongSafe(advLossPctField.getText(), 45L),
                (int) parseLongSafe(advRepsField.getText(), 2L),
                advPartGroupField.getText(),
                advAutoRestoreCheck.isSelected()
        );
        runRmiAction("Expérience Chaos " + cfg.type() + " sur " + targetNode, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                ChaosExperimentRun run = svc.startChaosExperiment(cfg);
                Platform.runLater(() -> appendLocalLog("Expérience lancée : " + run.experimentId()
                        + " (" + run.type() + ") sur " + run.targetNodeId()));
            }
        });
    }

    private void configureExperimentNodeComboBox() {
        expNodeBox.setItems(FXCollections.observableArrayList(ChaosConfig.NODE_IDS));
        expNodeBox.getStyleClass().add("node-combo-box");
        expNodeBox.setPromptText("Sélectionner un nœud");
        expNodeBox.setEditable(false);
        expNodeBox.setFocusTraversable(true);
        expNodeBox.setVisibleRowCount(5);
        expNodeBox.setMinWidth(220);
        expNodeBox.setPrefWidth(240);
        expNodeBox.setMaxWidth(280);
        expNodeBox.getSelectionModel().clearSelection();
        expNodeBox.setValue(null);

        expNodeBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("combo-placeholder");
                if (empty || item == null || item.isBlank()) {
                    setText("Sélectionner un nœud");
                    getStyleClass().add("combo-placeholder");
                } else {
                    setText(item);
                }
            }
        });

        expNodeBox.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText((empty || item == null) ? null : item);
            }
        });

        expNodeBox.valueProperty().addListener((obs, oldVal, newVal) -> updateExperimentSelectionUi());
        expNodeBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> updateExperimentSelectionUi());
        expNodeBox.setOnAction(e -> updateExperimentSelectionUi());
    }

    private String getSelectedExperimentNode() {
        String value = expNodeBox.getValue();
        if (value == null || value.isBlank()) {
            value = expNodeBox.getSelectionModel().getSelectedItem();
        }
        return (value == null || value.isBlank()) ? null : value;
    }

    private void updateExperimentSelectionUi() {
        String selected = getSelectedExperimentNode();
        boolean hasSelection = selected != null;
        if (hasSelection) {
            expSelectionStatusLabel.setText("Cible sélectionnée : " + selected);
            expSelectionStatusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #38bdf8;");
        } else {
            expSelectionStatusLabel.setText("Sélectionnez un nœud cible pour activer les scénarios");
            expSelectionStatusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #94a3b8;");
        }
        boolean disableActions = !rmiConnected || !hasSelection;
        expCrashBtn.setDisable(disableActions);
        expNetLossBtn.setDisable(disableActions);
        expRestoreBtn.setDisable(disableActions);
        advStartBtn.setDisable(disableActions);
        emergencyStopBtn.setDisable(!rmiConnected);
    }

    private void executeExperimentForSelectedNode(Consumer<String> action) {
        String targetNode = getSelectedExperimentNode();
        if (targetNode == null) {
            appendLocalLog("[INFO] Veuillez sélectionner un nœud cible avant d'exécuter un scénario.");
            updateExperimentSelectionUi();
            return;
        }
        action.accept(targetNode);
    }

    private Node buildEventLogsView() {
        Label heading = new Label("Journal complet des événements distribués");
        heading.getStyleClass().add("section-title");

        TextField filterField = new TextField();
        filterField.setPromptText("Filtrer par nœud, type (NODE_FAILED, ANOMALY_DETECTED, TASK_REASSIGNED...) ou texte...");
        HBox.setHgrow(filterField, Priority.ALWAYS);
        filterField.textProperty().addListener((obs, oldVal, newVal) -> {
            String query = newVal == null ? "" : newVal.trim().toLowerCase(Locale.ROOT);
            filteredEvents.setPredicate(item -> query.isEmpty() || item.toLowerCase(Locale.ROOT).contains(query));
        });

        Button clearBtn = new Button("Effacer le journal");
        clearBtn.getStyleClass().add("btn-secondary");
        clearBtn.setOnAction(e -> {
            eventLogItems.clear();
            seenEventKeys.clear();
        });

        HBox toolbar = new HBox(10, filterField, clearBtn);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        ListView<String> fullList = new ListView<>(filteredEvents);
        VBox.setVgrow(fullList, Priority.ALWAYS);

        return new VBox(10, heading, toolbar, fullList);
    }

    private Node buildSettingsView() {
        VBox thresholdsPanel = new VBox(12);
        thresholdsPanel.getStyleClass().add("dark-panel");
        thresholdsPanel.setPadding(new Insets(18));
        thresholdsPanel.setMaxWidth(720);

        Label title = new Label("Paramètres du détecteur de pannes (FailureDetectorConfig)");
        title.getStyleClass().add("section-title");

        intervalField.setPrefWidth(110);
        suspectField.setPrefWidth(110);
        failedField.setPrefWidth(110);
        applyConfigBtn.getStyleClass().add("btn-primary");
        settingsFeedbackLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #94a3b8;");

        HBox row1 = new HBox(12, new Label("Intervalle heartbeat (ms) :"), intervalField);
        row1.setAlignment(Pos.CENTER_LEFT);
        HBox row2 = new HBox(12, new Label("Seuil SUSPECT (ms) :     "), suspectField);
        row2.setAlignment(Pos.CENTER_LEFT);
        HBox row3 = new HBox(12, new Label("Seuil FAILED (ms) :      "), failedField);
        row3.setAlignment(Pos.CENTER_LEFT);

        thresholdsPanel.getChildren().addAll(title, row1, row2, row3, applyConfigBtn, settingsFeedbackLabel);

        VBox endpointsPanel = new VBox(6);
        endpointsPanel.getStyleClass().add("dark-panel");
        endpointsPanel.setPadding(new Insets(18));
        endpointsPanel.setMaxWidth(720);
        Label epTitle = new Label("Points de terminaison réseau et persistance ChaosLab 2.0");
        epTitle.getStyleClass().add("section-title");
        endpointsPanel.getChildren().addAll(
                epTitle,
                new Label("• UDP Heartbeats : " + ChaosConfig.COORDINATOR_HOST + ":" + ChaosConfig.UDP_HEARTBEAT_PORT),
                new Label("• Java RMI       : rmi://" + ChaosConfig.RMI_HOST + ":" + ChaosConfig.RMI_PORT + "/" + ChaosConfig.RMI_SERVICE_NAME),
                new Label("• ActiveMQ JMS   : " + ChaosConfig.JMS_BROKER_URL + " (Topic: " + ChaosConfig.JMS_TOPIC_NAME + ")"),
                new Label("• API REST SOA   : " + ChaosConfig.REST_BASE_URL + "/api/health"),
                new Label("• Contrôle TCP   : ports " + ChaosConfig.NODE_CONTROL_BASE_PORT + " à " + (ChaosConfig.NODE_CONTROL_BASE_PORT + 4)),
                new Label("• Base SQLite    : " + ChaosConfig.DB_PATH)
        );

        return new VBox(14, thresholdsPanel, endpointsPanel);
    }

    private void switchView(UiViewId viewId) {
        Node target = views.get(viewId);
        if (target == null) {
            return;
        }
        topStatusBar.setActivePage(viewId);
        contentContainer.getChildren().setAll(target);
        FadeTransition ft = new FadeTransition(Duration.millis(150), target);
        ft.setFromValue(0.35);
        ft.setToValue(1.0);
        ft.play();
    }

    private void wireGlobalActions() {
        topStatusBar.setOnReconnect(this::connectAsync);
        topStatusBar.setOnStartSimulation(() -> runRmiAction("Démarrer la simulation", () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.startSimulation();
            }
        }));
        topStatusBar.setOnStopSimulation(() -> runRmiAction("Arrêter la simulation", () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.stopSimulation();
            }
        }));
        applyConfigBtn.setOnAction(e -> applyThresholds());
    }

    private void selectNode(String nodeId) {
        this.selectedNodeId = nodeId;
        for (Map.Entry<String, NodeCardView> entry : nodeCards.entrySet()) {
            entry.getValue().setSelected(entry.getKey().equals(nodeId));
        }
        if (latestSnapshot != null) {
            topologyPane.updateState(rmiConnected, selectedNodeId, latestSnapshot.getNodes());
            updateTopologyInspector(latestSnapshot);
        }
    }

    private void applyThresholds() {
        try {
            long interval = Long.parseLong(intervalField.getText().trim());
            long suspect = Long.parseLong(suspectField.getText().trim());
            long failed = Long.parseLong(failedField.getText().trim());
            FailureDetectorConfig cfg = new FailureDetectorConfig(interval, suspect, failed);
            runRmiAction("Mettre à jour les seuils", () -> {
                CoordinatorService svc = coordinatorService;
                if (svc != null) {
                    svc.updateDetectorConfig(cfg);
                }
            });
            settingsFeedbackLabel.setText("Seuils appliqués : " + interval + " / " + suspect + " / " + failed + " ms");
            settingsFeedbackLabel.setStyle("-fx-text-fill: #22c55e;");
            appendLocalLog("Seuils appliqués via RMI : intervalle=" + interval + " ms, SUSPECT=" + suspect + " ms, FAILED=" + failed + " ms");
        } catch (IllegalArgumentException ex) {
            settingsFeedbackLabel.setText("Erreur : " + ex.getMessage());
            settingsFeedbackLabel.setStyle("-fx-text-fill: #ef4444;");
            appendLocalLog("[ERREUR] Seuils invalides : " + ex.getMessage());
        }
    }

    // --- NodeDetailsDialog.NodeActionHandler ---

    @Override
    public void onViewDetails(String nodeId) {
        selectNode(nodeId);
        NodeDetailsDialog dialog = openDialogs.computeIfAbsent(nodeId, id -> new NodeDetailsDialog(id, this));
        if (latestSnapshot != null) {
            NodeInfo info = findNode(latestSnapshot.getNodes(), nodeId);
            dialog.update(info, latestSnapshot.getCoordinatorTimestampMs(), latestSnapshot.getRecentEvents());
        }
        dialog.show();
    }

    @Override
    public void onStopNode(String nodeId) {
        selectNode(nodeId);
        runRmiAction("Arrêt du nœud " + nodeId, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.stopNode(nodeId);
            }
        });
    }

    @Override
    public void onRestartNode(String nodeId) {
        selectNode(nodeId);
        runRmiAction("Redémarrage de " + nodeId, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.restartNode(nodeId);
            }
        });
    }

    @Override
    public void onSimulateFailure(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        selectNode(nodeId);
        runRmiAction("Simulation de panne sur " + nodeId, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.stopNode(nodeId);
            }
        });
    }

    @Override
    public void onSimulateNetworkLoss(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        selectNode(nodeId);
        runRmiAction("Simulation perte réseau sur " + nodeId, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.simulateNetworkFailure(nodeId);
            }
        });
    }

    @Override
    public void onRestoreNode(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        selectNode(nodeId);
        runRmiAction("Restauration de " + nodeId, () -> {
            CoordinatorService svc = coordinatorService;
            if (svc != null) {
                svc.restartNode(nodeId);
            }
        });
    }

    // --- RMI & JMS communication (always off FX thread) ---

    private void connectAsync() {
        actionExecutor.submit(() -> {
            boolean rmiOk = connectRmi();
            boolean jmsOk = connectJms();
            Platform.runLater(() -> {
                if (!rmiOk || latestSnapshot == null) {
                    updateConnectionUiState(rmiOk, jmsOk, 0, false);
                }
            });
        });
    }

    private boolean connectRmi() {
        synchronized (connectionLock) {
            CoordinatorService existing = this.coordinatorService;
            if (existing != null) {
                try {
                    if (existing.ping()) {
                        return true;
                    }
                } catch (Exception ignored) {
                    this.coordinatorService = null;
                }
            }
            try {
                Registry registry;
                if (SecurityConfig.isTlsEnabled()) {
                    var ssl = RmiSslSocketFactoryProvider.createFromEnvIfEnabled();
                    registry = LocateRegistry.getRegistry(ChaosConfig.RMI_HOST, ChaosConfig.RMI_PORT,
                            ssl != null ? ssl.clientSocketFactory() : null);
                } else {
                    registry = LocateRegistry.getRegistry(ChaosConfig.RMI_HOST, ChaosConfig.RMI_PORT);
                }
                CoordinatorService stub = (CoordinatorService) registry.lookup(ChaosConfig.RMI_SERVICE_NAME);
                stub.ping();

                var aiStatus = stub.getAiStatus();
                var secStatus = stub.getSecuritySummary();
                var aiHist = stub.getAiHistory();
                var recs = stub.getAiRecommendations(false);

                this.coordinatorService = stub;
                this.consecutivePollErrors = 0;

                Platform.runLater(() -> {
                    appendLocalLog("Connecté au coordinateur via Java RMI ("
                            + ChaosConfig.RMI_HOST + ":" + ChaosConfig.RMI_PORT
                            + (SecurityConfig.isTlsEnabled() ? " [TLS]" : "") + ")");
                    aiAssistantPanel.updateStatus(aiStatus);
                    aiAssistantPanel.updateConversation(aiHist);
                    aiAssistantPanel.updateRecommendations(recs);
                    securityPanel.updateSummary(secStatus);
                });
                return true;
            } catch (Exception e) {
                this.coordinatorService = null;
                ChaosLogger.warn("UI-RMI", "Connexion RMI indisponible : " + e.getMessage());
                Platform.runLater(() -> appendLocalLog("[INFO] En attente du coordinateur RMI (" + e.getMessage() + ")"));
                return false;
            }
        }
    }

    private boolean connectJms() {
        synchronized (connectionLock) {
            if (jmsSubscriber != null && jmsSubscriber.isConnected()) {
                return true;
            }
            if (jmsSubscriber != null) {
                jmsSubscriber.close();
            }
            jmsSubscriber = new JmsEventSubscriber(event -> Platform.runLater(() -> recordEvent(event)));
            boolean ok = jmsSubscriber.connect();
            if (ok) {
                Platform.runLater(() -> appendLocalLog("Abonné au Topic JMS '" + ChaosConfig.JMS_TOPIC_NAME + "'"));
            }
            return ok;
        }
    }

    private void pollCoordinatorTick() {
        CoordinatorService svc = coordinatorService;
        if (svc == null) {
            if (connectRmi()) {
                boolean jmsOk = connectJms();
                Platform.runLater(() -> {
                    if (latestSnapshot == null) {
                        updateConnectionUiState(true, jmsOk, 0, false);
                    }
                });
            }
            return;
        }
        try {
            CoordinatorSnapshot snapshot = svc.getSnapshot();
            this.latestSnapshot = snapshot;
            this.consecutivePollErrors = 0;

            boolean jmsSubscribed = jmsSubscriber != null && jmsSubscriber.isConnected();
            if (!jmsSubscribed && snapshot.isJmsActive()) {
                jmsSubscribed = connectJms();
            }
            final boolean jmsStatus = jmsSubscribed;

            pollTickCounter++;
            boolean fetchSecondary = (pollTickCounter % 3 == 1);

            ClusterAnalyticsDto analytics = null;
            List<IncidentRecord> incidents = null;
            IsolationForestDetector.ModelStatus mlStatus = null;
            List<AnomalyDetectionResult> anomalies = null;
            List<NodeRiskAssessment> risks = null;
            TaskManagementService.TaskSummary taskSummary = null;
            List<DistributedTask> tasks = null;
            List<ChaosExperimentRun> expRuns = null;
            List<AIRecommendation> recs = null;
            boolean secondaryLoaded = false;

            if (fetchSecondary) {
                try {
                    analytics = svc.getClusterAnalytics();
                    incidents = svc.getRecentIncidents(40);
                    mlStatus = svc.getMlStatus();
                    anomalies = svc.getAnomalyResults();
                    risks = svc.getRiskAssessments();
                    taskSummary = svc.getTaskSummary();
                    tasks = svc.getAllTasks();
                    expRuns = svc.getChaosExperimentHistory();
                    recs = svc.getAiRecommendations(false);
                    secondaryLoaded = true;
                } catch (Exception secEx) {
                    ChaosLogger.warn("UI-RMI", "Erreur lors de la récupération des données secondaires : " + secEx.getMessage());
                }
            }

            final ClusterAnalyticsDto fAnalytics = analytics;
            final List<IncidentRecord> fIncidents = incidents;
            final IsolationForestDetector.ModelStatus fMlStatus = mlStatus;
            final List<AnomalyDetectionResult> fAnomalies = anomalies;
            final List<NodeRiskAssessment> fRisks = risks;
            final TaskManagementService.TaskSummary fTaskSummary = taskSummary;
            final List<DistributedTask> fTasks = tasks;
            final List<ChaosExperimentRun> fExpRuns = expRuns;
            final List<AIRecommendation> fRecs = recs;
            final boolean applySecondary = secondaryLoaded;

            Platform.runLater(() -> {
                applySnapshot(snapshot, jmsStatus, fAnalytics);
                if (applySecondary) {
                    monitoringChartsPanel.updateFromSnapshot(snapshot.getNodes(), fAnalytics, fIncidents);
                    analyticsMlPanel.updateData(fAnalytics, fMlStatus, fAnomalies, fRisks);
                    tasksPanel.updateData(fTaskSummary, fTasks);
                    aiAssistantPanel.updateRecommendations(fRecs);
                    updateExperimentHistoryList(fExpRuns);
                } else {
                    monitoringChartsPanel.updateFromSnapshot(snapshot.getNodes(), null, null);
                }
            });
        } catch (Exception e) {
            consecutivePollErrors++;
            ChaosLogger.warn("UI-RMI", "Échec polling RMI (" + consecutivePollErrors + ") : " + e.getMessage());
            if (consecutivePollErrors < 2) {
                try {
                    if (svc.ping()) {
                        return;
                    }
                } catch (Exception ignored) {
                    // Confirme la perte de connexion ci-dessous
                }
            }
            this.coordinatorService = null;
            this.latestSnapshot = null;
            Platform.runLater(() -> {
                appendLocalLog("[WARN] Connexion RMI interrompue : " + e.getMessage());
                updateConnectionUiState(false, false, 0, false);
                topologyPane.updateState(false, selectedNodeId, List.of());
            });
        }
    }

    private void applySnapshot(CoordinatorSnapshot snapshot, boolean jmsSubscribed, ClusterAnalyticsDto analytics) {
        if (!configPopulatedFromServer && snapshot.getConfig() != null) {
            intervalField.setText(String.valueOf(snapshot.getConfig().getHeartbeatIntervalMs()));
            suspectField.setText(String.valueOf(snapshot.getConfig().getSuspectThresholdMs()));
            failedField.setText(String.valueOf(snapshot.getConfig().getFailedThresholdMs()));
            configPopulatedFromServer = true;
        }

        List<NodeInfo> nodes = snapshot.getNodes();
        long refTime = snapshot.getCoordinatorTimestampMs();

        int activeCount = 0;
        int failedCount = 0;
        int suspectCount = 0;
        int recoveringCount = 0;
        int totalFailures = 0;

        for (NodeInfo info : nodes) {
            switch (info.getState()) {
                case ACTIVE -> activeCount++;
                case FAILED -> failedCount++;
                case SUSPECT -> suspectCount++;
                case RECOVERING -> recoveringCount++;
                case STOPPED -> { }
            }
            totalFailures += info.getFailureCount();

            NodeCardView card = nodeCards.get(info.getNodeId());
            if (card != null) {
                card.update(info, refTime);
            }
            NodeManagementRow row = managementRows.get(info.getNodeId());
            if (row != null) {
                row.update(info, refTime);
            }
            NodeDetailsDialog dlg = openDialogs.get(info.getNodeId());
            if (dlg != null && dlg.isShowing()) {
                dlg.update(info, refTime, snapshot.getRecentEvents());
            }
        }

        kpiTotalNodes.setValue(String.valueOf(nodes.size()), "5 JVM configurés");
        kpiActiveNodes.setValue(String.valueOf(activeCount), activeCount + " / " + nodes.size() + " disponibles");
        kpiFailedNodes.setValue(String.valueOf(failedCount), failedCount > 0 ? "Intervention requise" : "Aucune panne active");
        kpiSuspectNodes.setValue(String.valueOf(suspectCount), "Sous surveillance");
        kpiRecoveringNodes.setValue(String.valueOf(recoveringCount), "Reconnexion en cours");
        kpiTotalFailures.setValue(String.valueOf(totalFailures), "Cumul de la session");

        if (analytics != null) {
            kpiAvailability.setValue(
                    analytics.clusterAvailabilityPercent() >= 0.0
                            ? String.format(Locale.ROOT, "%.1f %%", analytics.clusterAvailabilityPercent()) : "—",
                    "Sur la fenêtre observée"
            );
            String mttdStr = analytics.averageDetectionTimeMs() >= 0.0
                    ? TimeFormatter.formatDurationMs(Math.round(analytics.averageDetectionTimeMs())) : "—";
            String mttrStr = analytics.averageRecoveryTimeMs() >= 0.0
                    ? TimeFormatter.formatDurationMs(Math.round(analytics.averageRecoveryTimeMs())) : "—";
            kpiMttdMttr.setValue(mttdStr + " / " + mttrStr, "Temps détection / reprise");
            kpiAnomalies.setValue(String.valueOf(analytics.totalAnomalies()),
                    analytics.highRiskNodesCount() + " nœud(s) à risque élevé");
            kpiReassigned.setValue(String.valueOf(analytics.reassignedTasksCount()), "Reprises automatiques");
        }

        updateConnectionUiState(true, jmsSubscribed, activeCount, snapshot.isSimulationRunning());
        topologyPane.updateState(true, selectedNodeId, nodes);
        updateTopologyInspector(snapshot);

        if (!jmsSubscribed || seenEventKeys.isEmpty()) {
            List<ChaosEvent> events = snapshot.getRecentEvents();
            for (int i = events.size() - 1; i >= 0; i--) {
                recordEvent(events.get(i));
            }
        }
    }

    private void updateExperimentHistoryList(List<ChaosExperimentRun> runs) {
        if (runs == null) {
            return;
        }
        expHistoryItems.clear();
        for (ChaosExperimentRun r : runs) {
            expHistoryItems.add(String.format("%s | %-8s | %-18s | %-6s | %-17s | %s",
                    TimeFormatter.formatTimestamp(r.startedAtMs()),
                    r.experimentId(),
                    r.type().name(),
                    r.targetNodeId(),
                    r.status(),
                    r.summary()));
        }
    }

    private void updateTopologyInspector(CoordinatorSnapshot snapshot) {
        NodeInfo info = findNode(snapshot.getNodes(), selectedNodeId);
        if (info == null) {
            topoSelectedInfo.setText("Aucune donnée disponible pour " + selectedNodeId);
            return;
        }
        topoSelectedInfo.setText(
                "Identifiant : " + info.getNodeId() + "\n"
                        + "État : " + info.getState().name() + "\n"
                        + "Risque ML : " + info.getRiskLevel()
                        + (info.getAnomalyScore() >= 0 ? String.format(Locale.ROOT, " (IF=%.2f)", info.getAnomalyScore()) : "") + "\n"
                        + "PID : " + (info.getPid() > 0 ? info.getPid() : "—") + "\n"
                        + "Latence : " + (info.getLatencyMs() >= 0 ? String.format(Locale.ROOT, "%.0f ms", info.getLatencyMs()) : "—") + "\n"
                        + "Tâches actives : " + info.getActiveTaskCount() + "\n"
                        + "Pannes : " + info.getFailureCount() + "\n"
                        + "Disponibilité : " + (info.getAvailabilityPercent() >= 0.0
                        ? String.format(Locale.ROOT, "%.1f %%", info.getAvailabilityPercent()) : "—")
        );
    }

    private static NodeInfo findNode(List<NodeInfo> nodes, String nodeId) {
        if (nodes == null || nodeId == null) {
            return null;
        }
        for (NodeInfo n : nodes) {
            if (nodeId.equals(n.getNodeId())) {
                return n;
            }
        }
        return null;
    }

    private void recordEvent(ChaosEvent event) {
        if (event == null) {
            return;
        }
        String key = event.getTimestampMs() + "|" + event.getNodeId() + "|" + event.getType() + "|" + event.getMessage();
        if (!seenEventKeys.add(key)) {
            return;
        }
        if (seenEventKeys.size() > 1000) {
            seenEventKeys.clear();
        }
        String tag = "JMS_TOPIC".equals(event.getSourceChannel()) ? "[JMS]" : "[" + event.getSourceChannel() + "]";
        String durationPart = event.getDetectionDurationMs() >= 0
                ? " [détection: " + TimeFormatter.formatDurationMs(event.getDetectionDurationMs()) + "]"
                : "";
        String line = String.format("%s %-12s %-23s %s%s",
                TimeFormatter.formatTimestamp(event.getTimestampMs()),
                tag,
                event.getType().name(),
                event.getMessage(),
                durationPart);

        eventLogItems.add(0, line);
        if (eventLogItems.size() > MAX_LOG_ITEMS) {
            eventLogItems.remove(eventLogItems.size() - 1);
        }
    }

    private void appendLocalLog(String message) {
        String line = TimeFormatter.formatTimestamp(System.currentTimeMillis()) + " [UI]         " + message;
        eventLogItems.add(0, line);
        if (eventLogItems.size() > MAX_LOG_ITEMS) {
            eventLogItems.remove(eventLogItems.size() - 1);
        }
    }

    private void updateConnectionUiState(boolean rmiOk, boolean jmsOk, int activeNodes, boolean simRunning) {
        this.rmiConnected = rmiOk;
        topStatusBar.updateStatus(rmiOk, jmsOk, activeNodes, simRunning);
        applyConfigBtn.setDisable(!rmiOk);
        updateExperimentSelectionUi();
        analyticsMlPanel.setControlsConnected(rmiOk);
        tasksPanel.setControlsConnected(rmiOk);
        aiAssistantPanel.setControlsConnected(rmiOk);
        for (NodeCardView card : nodeCards.values()) {
            card.setControlsConnected(rmiOk);
        }
        for (NodeManagementRow row : managementRows.values()) {
            row.setControlsConnected(rmiOk);
        }
    }

    private void runRmiAction(String label, RmiTask task) {
        actionExecutor.submit(() -> {
            try {
                task.execute();
            } catch (Exception e) {
                Platform.runLater(() -> appendLocalLog("[ERREUR] " + label + " : " + e.getMessage()));
            }
        });
    }

    private static long parseLongSafe(String txt, long fallback) {
        try {
            return Long.parseLong(txt.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    @FunctionalInterface
    private interface RmiTask {
        void execute() throws Exception;
    }

    private static final class NodeManagementRow extends HBox {
        private final Label statePill = new Label("STOPPED");
        private final Label infoLabel = new Label("En attente...");
        private final Button detailsBtn = new Button("View Details");
        private final Button stopBtn = new Button("Stop");
        private final Button restartBtn = new Button("Restart");
        private final Button failBtn = new Button("Simulate Failure");
        private final Button netLossBtn = new Button("Network Loss");
        private final Button restoreBtn = new Button("Restore");

        NodeManagementRow(String nodeId, NodeDetailsDialog.NodeActionHandler handler) {
            getStyleClass().add("dark-panel");
            setPadding(new Insets(12, 14, 12, 14));
            setSpacing(10);
            setAlignment(Pos.CENTER_LEFT);

            Label name = new Label(nodeId);
            name.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #f8fafc;");
            name.setPrefWidth(68);

            statePill.setPadding(new Insets(3, 10, 3, 10));
            statePill.setPrefWidth(95);
            statePill.setAlignment(Pos.CENTER);
            statePill.setStyle("-fx-background-color: #64748b; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 999;");

            infoLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #cbd5e1;");
            HBox.setHgrow(infoLabel, Priority.ALWAYS);

            detailsBtn.getStyleClass().add("btn-secondary");
            stopBtn.getStyleClass().add("btn-secondary");
            restartBtn.getStyleClass().add("btn-primary");
            failBtn.getStyleClass().add("btn-danger");
            netLossBtn.getStyleClass().add("btn-warning");
            restoreBtn.getStyleClass().add("btn-success");

            detailsBtn.setOnAction(e -> handler.onViewDetails(nodeId));
            stopBtn.setOnAction(e -> handler.onStopNode(nodeId));
            restartBtn.setOnAction(e -> handler.onRestartNode(nodeId));
            failBtn.setOnAction(e -> handler.onSimulateFailure(nodeId));
            netLossBtn.setOnAction(e -> handler.onSimulateNetworkLoss(nodeId));
            restoreBtn.setOnAction(e -> handler.onRestoreNode(nodeId));

            getChildren().addAll(name, statePill, infoLabel, detailsBtn, stopBtn, restartBtn, failBtn, netLossBtn, restoreBtn);
            setControlsConnected(false);
        }

        void setControlsConnected(boolean connected) {
            stopBtn.setDisable(!connected);
            restartBtn.setDisable(!connected);
            failBtn.setDisable(!connected);
            netLossBtn.setDisable(!connected);
            restoreBtn.setDisable(!connected);
        }

        void update(NodeInfo info, long refNowMs) {
            statePill.setText(info.getState().name());
            statePill.setStyle("-fx-background-color: " + NodeCardView.colorHexForState(info.getState())
                    + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-background-radius: 999;");
            infoLabel.setText(String.format(Locale.ROOT,
                    "PID: %s  |  Lat: %s  |  HB: %d  |  Pannes: %d  |  Risque: %s  |  Tâches: %d  |  Dispo: %s",
                    info.getPid() > 0 ? info.getPid() : "—",
                    info.getLatencyMs() >= 0 ? String.format(Locale.ROOT, "%.0fms", info.getLatencyMs()) : "—",
                    info.getTotalHeartbeatsReceived(),
                    info.getFailureCount(),
                    info.getRiskLevel(),
                    info.getActiveTaskCount(),
                    info.getAvailabilityPercent() >= 0.0 ? String.format(Locale.ROOT, "%.1f%%", info.getAvailabilityPercent()) : "—"));
        }
    }
}
