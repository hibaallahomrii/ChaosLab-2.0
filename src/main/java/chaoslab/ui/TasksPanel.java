package chaoslab.ui;

import chaoslab.task.DistributedTask;
import chaoslab.task.TaskAttempt;
import chaoslab.task.TaskManagementService;
import chaoslab.task.TaskType;
import chaoslab.util.ChaosConfig;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * Vue Task Management & Tolérance aux pannes : soumission de tâches réelles sur les nœuds JVM,
 * réaffectation automatique lors d'une panne FAILED et prévention des doubles exécutions.
 */
public final class TasksPanel extends VBox {

    private final Label totalVal = new Label("0");
    private final Label runningVal = new Label("0");
    private final Label completedVal = new Label("0");
    private final Label reassignedVal = new Label("0");
    private final Label guaranteeLabel = new Label(TaskManagementService.GUARANTEE_DESCRIPTION);

    private final TextField nameField = new TextField("Calcul distribué");
    private final ComboBox<TaskType> typeBox = new ComboBox<>(FXCollections.observableArrayList(TaskType.values()));
    private final ComboBox<String> preferredNodeBox = new ComboBox<>();
    private final TextField stepsField = new TextField("14");
    private final TextField dedupField = new TextField();
    private final Button submitBtn = new Button("Soumettre la tâche");
    private final Button demoBatchBtn = new Button("Soumettre lot démo (nœuds actifs)");
    private final Button cancelSelectedBtn = new Button("Annuler tâche sélectionnée");

    private final ObservableList<String> taskLines = FXCollections.observableArrayList();
    private final ListView<String> taskListView = new ListView<>(taskLines);
    private List<DistributedTask> currentTasks = List.of();

    public TasksPanel(
            TaskSubmitHandler onSubmit,
            Runnable onDemoBatch,
            java.util.function.Consumer<String> onCancel) {
        setSpacing(12);

        HBox kpis = new HBox(12,
                createKpi("Total Tâches", totalVal, "#38bdf8"),
                createKpi("En cours", runningVal, "#f59e0b"),
                createKpi("Complétées", completedVal, "#22c55e"),
                createKpi("Réaffectations auto", reassignedVal, "#a855f7")
        );

        VBox formPanel = new VBox(10);
        formPanel.getStyleClass().add("dark-panel");
        formPanel.setPadding(new Insets(14));
        Label formTitle = new Label("Soumission de tâches distribuées résilientes");
        formTitle.getStyleClass().add("section-title");

        guaranteeLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #94a3b8;");
        guaranteeLabel.setWrapText(true);

        typeBox.setValue(TaskType.NUMERIC_COMPUTE);
        typeBox.setPrefWidth(190);

        ObservableList<String> nodes = FXCollections.observableArrayList();
        nodes.add("AUTO (équilibrage)");
        nodes.addAll(ChaosConfig.NODE_IDS);
        preferredNodeBox.setItems(nodes);
        preferredNodeBox.setValue("AUTO (équilibrage)");
        preferredNodeBox.setPrefWidth(175);

        nameField.setPrefWidth(180);
        stepsField.setPrefWidth(65);
        dedupField.setPromptText("Clé dédup (optionnel)");
        dedupField.setPrefWidth(155);

        submitBtn.getStyleClass().add("btn-primary");
        demoBatchBtn.getStyleClass().add("btn-success");
        cancelSelectedBtn.getStyleClass().add("btn-danger");

        submitBtn.setOnAction(e -> {
            if (onSubmit == null) {
                return;
            }
            String pref = preferredNodeBox.getValue();
            String node = (pref == null || pref.startsWith("AUTO")) ? null : pref;
            int steps = parseSteps(stepsField.getText());
            onSubmit.submit(nameField.getText(), typeBox.getValue(), node, steps, dedupField.getText());
        });
        demoBatchBtn.setOnAction(e -> {
            if (onDemoBatch != null) {
                onDemoBatch.run();
            }
        });
        cancelSelectedBtn.setOnAction(e -> {
            int idx = taskListView.getSelectionModel().getSelectedIndex();
            if (onCancel != null && idx >= 0 && idx < currentTasks.size()) {
                onCancel.accept(currentTasks.get(idx).taskId());
            }
        });

        FlowPane controlsRow = new FlowPane(10, 8,
                new Label("Nom :"), nameField,
                new Label("Type :"), typeBox,
                new Label("Cible :"), preferredNodeBox,
                new Label("Étapes :"), stepsField,
                dedupField
        );
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        HBox buttonsRow = new HBox(10, submitBtn, demoBatchBtn, cancelSelectedBtn);
        buttonsRow.setAlignment(Pos.CENTER_LEFT);

        formPanel.getChildren().addAll(formTitle, guaranteeLabel, controlsRow, buttonsRow);

        VBox listPanel = new VBox(8);
        listPanel.getStyleClass().add("dark-panel");
        listPanel.setPadding(new Insets(14));
        VBox.setVgrow(listPanel, Priority.ALWAYS);
        Label listTitle = new Label("Suivi en direct des tâches, tentatives (attemptId) et réaffectations");
        listTitle.getStyleClass().add("section-title");
        VBox.setVgrow(taskListView, Priority.ALWAYS);
        listPanel.getChildren().addAll(listTitle, taskListView);

        getChildren().addAll(kpis, formPanel, listPanel);
        setControlsConnected(false);
    }

    public void setControlsConnected(boolean connected) {
        submitBtn.setDisable(!connected);
        demoBatchBtn.setDisable(!connected);
        cancelSelectedBtn.setDisable(!connected);
    }

    public void updateData(TaskManagementService.TaskSummary summary, List<DistributedTask> tasks) {
        if (summary != null) {
            totalVal.setText(String.valueOf(summary.totalTasks()));
            runningVal.setText(String.valueOf(summary.runningTasks()));
            completedVal.setText(String.valueOf(summary.completedTasks()));
            reassignedVal.setText(String.valueOf(summary.totalReassignmentsCount()));
        }
        this.currentTasks = tasks == null ? List.of() : tasks;
        int selectedIndex = taskListView.getSelectionModel().getSelectedIndex();
        taskLines.clear();
        for (DistributedTask t : this.currentTasks) {
            StringBuilder hist = new StringBuilder();
            if (t.executionHistory() != null && !t.executionHistory().isEmpty()) {
                for (TaskAttempt a : t.executionHistory()) {
                    if (hist.length() > 0) {
                        hist.append(" -> ");
                    }
                    hist.append(a.attemptId()).append("@").append(a.nodeId()).append("(").append(a.outcome()).append(")");
                }
            }
            taskLines.add(String.format("%-9s | %-15s | %-18s | %-6s | %-10s | %3d%% | retries=%d | %s%s",
                    t.taskId(),
                    t.attemptId(),
                    t.taskType().name(),
                    t.assignedNodeId() == null ? "—" : t.assignedNodeId(),
                    t.status().name(),
                    t.progressPercent(),
                    t.retryCount(),
                    t.resultSummary(),
                    hist.length() > 0 ? " [" + hist + "]" : ""));
        }
        if (selectedIndex >= 0 && selectedIndex < taskLines.size()) {
            taskListView.getSelectionModel().select(selectedIndex);
        }
    }

    private static int parseSteps(String text) {
        try {
            return Math.max(4, Math.min(20, Integer.parseInt(text.trim())));
        } catch (Exception e) {
            return 14;
        }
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

    @FunctionalInterface
    public interface TaskSubmitHandler {
        void submit(String name, TaskType type, String preferredNode, int steps, String dedupKey);
    }
}
