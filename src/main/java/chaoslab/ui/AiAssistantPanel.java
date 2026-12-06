package chaoslab.ui;

import chaoslab.ai.AIRecommendation;
import chaoslab.ai.ChaosLabAIAssistant;
import chaoslab.util.TimeFormatter;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/**
 * Vue AI Assistant : diagnostic contextuel factuel + recommandations soumises
 * obligatoirement à la validation humaine (Accepter / Refuser).
 */
public final class AiAssistantPanel extends VBox {

    private final Label providerStatusLabel = new Label("Mode IA : en attente de connexion...");
    private final ObservableList<String> chatLines = FXCollections.observableArrayList();
    private final ListView<String> chatListView = new ListView<>(chatLines);
    private final TextField questionField = new TextField();
    private final Button sendBtn = new Button("Envoyer");
    private final Button refreshRecsBtn = new Button("Actualiser recommandations");

    private final VBox recommendationsContainer = new VBox(8);
    private final Consumer<String> onAskQuestion;
    private final Runnable onRefreshRecs;
    private final Consumer<String> onAcceptRec;
    private final Consumer<String> onRejectRec;

    public AiAssistantPanel(
            Consumer<String> onAskQuestion,
            Runnable onRefreshRecs,
            Consumer<String> onAcceptRec,
            Consumer<String> onRejectRec) {
        this.onAskQuestion = onAskQuestion;
        this.onRefreshRecs = onRefreshRecs;
        this.onAcceptRec = onAcceptRec;
        this.onRejectRec = onRejectRec;

        setSpacing(12);

        // Header banner
        VBox banner = new VBox(6);
        banner.getStyleClass().add("dark-panel");
        banner.setPadding(new Insets(12, 14, 12, 14));
        Label title = new Label("Assistant IA ChaosLab 2.0 (Analyse Factuelle & Contrôle Humain)");
        title.getStyleClass().add("section-title");
        providerStatusLabel.setStyle("-fx-text-fill: #38bdf8; -fx-font-size: 12px; -fx-font-weight: bold;");
        providerStatusLabel.setWrapText(true);
        Label safetyNote = new Label("Garde-fou : aucune action corrective critique n'est exécutée automatiquement sans votre clic explicite sur « Accepter ».");
        safetyNote.getStyleClass().add("muted-text");
        safetyNote.setWrapText(true);
        banner.getChildren().addAll(title, providerStatusLabel, safetyNote);

        // Left: Chat conversation
        VBox chatBox = new VBox(10);
        chatBox.getStyleClass().add("dark-panel");
        chatBox.setPadding(new Insets(14));
        HBox.setHgrow(chatBox, Priority.ALWAYS);

        Label chatTitle = new Label("Conversation diagnostique");
        chatTitle.getStyleClass().add("section-title");

        FlowPane quickChips = new FlowPane(6, 6);
        addQuickChip(quickChips, "Quel nœud est le plus risqué ?");
        addQuickChip(quickChips, "Pourquoi un nœud a échoué ?");
        addQuickChip(quickChips, "État des tâches et réaffectations ?");
        addQuickChip(quickChips, "Que recommandes-tu ?");

        VBox.setVgrow(chatListView, Priority.ALWAYS);

        questionField.setPromptText("Posez une question sur l'état réel du cluster, les pannes, le score ML...");
        HBox.setHgrow(questionField, Priority.ALWAYS);
        questionField.setOnAction(e -> submitQuestion());
        sendBtn.getStyleClass().add("btn-primary");
        sendBtn.setOnAction(e -> submitQuestion());

        HBox inputRow = new HBox(8, questionField, sendBtn);
        inputRow.setAlignment(Pos.CENTER_LEFT);
        chatBox.getChildren().addAll(chatTitle, quickChips, chatListView, inputRow);

        // Right: Human-in-the-loop Recommendations
        VBox recsPanel = new VBox(10);
        recsPanel.getStyleClass().add("dark-panel");
        recsPanel.setPadding(new Insets(14));
        recsPanel.setPrefWidth(410);
        recsPanel.setMinWidth(350);

        refreshRecsBtn.getStyleClass().add("btn-secondary");
        refreshRecsBtn.setOnAction(e -> {
            if (onRefreshRecs != null) {
                onRefreshRecs.run();
            }
        });
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox recsHeader = new HBox(8, new Label("Recommandations actionnables"), sp, refreshRecsBtn);
        ((Label) recsHeader.getChildren().get(0)).getStyleClass().add("section-title");
        recsHeader.setAlignment(Pos.CENTER_LEFT);

        javafx.scene.control.ScrollPane recsScroll = new javafx.scene.control.ScrollPane(recommendationsContainer);
        recsScroll.setFitToWidth(true);
        VBox.setVgrow(recsScroll, Priority.ALWAYS);

        recsPanel.getChildren().addAll(recsHeader, recsScroll);

        HBox split = new HBox(12, chatBox, recsPanel);
        VBox.setVgrow(split, Priority.ALWAYS);

        getChildren().addAll(banner, split);
        setControlsConnected(false);
    }

    private void addQuickChip(FlowPane container, String prompt) {
        Button chip = new Button(prompt);
        chip.getStyleClass().add("btn-secondary");
        chip.setStyle("-fx-font-size: 11px; -fx-padding: 4 9 4 9;");
        chip.setOnAction(e -> {
            questionField.setText(prompt);
            submitQuestion();
        });
        container.getChildren().add(chip);
    }

    private void submitQuestion() {
        String q = questionField.getText();
        if (q == null || q.isBlank() || onAskQuestion == null) {
            return;
        }
        questionField.clear();
        sendBtn.setDisable(true);
        onAskQuestion.accept(q.trim());
    }

    public void setControlsConnected(boolean connected) {
        sendBtn.setDisable(!connected);
        refreshRecsBtn.setDisable(!connected);
    }

    public void updateStatus(ChaosLabAIAssistant.AssistantStatus status) {
        if (status == null) {
            return;
        }
        providerStatusLabel.setText(status.modeDescription()
                + " | Fournisseur : " + status.providerName()
                + (status.externalApiConfigured() ? " (" + status.configuredModel() + ")" : ""));
        providerStatusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: "
                + (status.externalApiConfigured() ? "#22c55e;" : "#f59e0b;"));
    }

    public void updateConversation(List<ChaosLabAIAssistant.ChatMessage> messages) {
        sendBtn.setDisable(false);
        if (messages == null) {
            return;
        }
        chatLines.clear();
        for (ChaosLabAIAssistant.ChatMessage m : messages) {
            String prefix = "USER".equals(m.role()) ? "[VOUS]" : "[IA " + m.provider() + "]";
            chatLines.add(TimeFormatter.formatTimestamp(m.timestampMs()) + " " + prefix + "\n" + m.content());
        }
        if (!chatLines.isEmpty()) {
            chatListView.scrollTo(chatLines.size() - 1);
        }
    }

    public void updateRecommendations(List<AIRecommendation> recs) {
        recommendationsContainer.getChildren().clear();
        if (recs == null || recs.isEmpty()) {
            Label empty = new Label("Aucune recommandation active. Lancez une panne ou actualisez l'analyse.");
            empty.getStyleClass().add("muted-text");
            empty.setWrapText(true);
            recommendationsContainer.getChildren().add(empty);
            return;
        }

        for (AIRecommendation rec : recs) {
            VBox card = new VBox(6);
            card.setPadding(new Insets(10));
            card.setStyle("-fx-background-color: #0f172a; -fx-border-color: #334155; -fx-border-radius: 8; -fx-background-radius: 8;");

            Label top = new Label(rec.id() + " • " + rec.actionType() + " → " + rec.targetNodeId()
                    + " [" + rec.status() + "]");
            top.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: #f8fafc;");
            top.setWrapText(true);

            Label meta = new Label("Priorité: " + rec.priority() + " | Risque action: " + rec.actionRisk());
            meta.setStyle("-fx-font-size: 11px; -fx-text-fill: #38bdf8;");
            meta.setWrapText(true);

            Label justif = new Label(rec.justification());
            justif.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #cbd5e1;");
            justif.setWrapText(true);

            card.getChildren().addAll(top, meta, justif);

            if (rec.status() == AIRecommendation.Status.PENDING) {
                Button accept = new Button("✓ Accepter et exécuter");
                accept.getStyleClass().add("btn-success");
                accept.setOnAction(e -> {
                    if (onAcceptRec != null) {
                        onAcceptRec.accept(rec.id());
                    }
                });
                Button reject = new Button("✕ Refuser");
                reject.getStyleClass().add("btn-danger");
                reject.setOnAction(e -> {
                    if (onRejectRec != null) {
                        onRejectRec.accept(rec.id());
                    }
                });
                HBox actions = new HBox(8, accept, reject);
                card.getChildren().add(actions);
            }
            recommendationsContainer.getChildren().add(card);
        }
    }
}
