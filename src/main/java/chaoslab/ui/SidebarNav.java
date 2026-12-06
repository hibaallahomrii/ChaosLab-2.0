package chaoslab.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Barre latérale gauche de navigation avec identité visuelle ChaosLab 2.0 et ses 11 vues.
 */
public final class SidebarNav extends VBox {

    private final Map<UiViewId, Button> buttons = new EnumMap<>(UiViewId.class);
    private final VBox navItemsBox = new VBox(5);

    public SidebarNav(Consumer<UiViewId> onNavigate) {
        getStyleClass().add("sidebar");
        setPrefWidth(240);
        setMinWidth(240);
        setMaxWidth(240);
        setPadding(new Insets(16, 12, 14, 12));
        setSpacing(8);

        Label emblem = new Label("CL2");
        emblem.getStyleClass().add("brand-badge");
        emblem.setPrefSize(40, 40);
        emblem.setMinSize(40, 40);

        Label brandTitle = new Label("ChaosLab 2.0");
        brandTitle.getStyleClass().add("brand-title");
        Label brandSub = new Label("Intelligent Fault Platform");
        brandSub.getStyleClass().add("brand-subtitle");

        VBox brandTexts = new VBox(1, brandTitle, brandSub);
        HBox brandBox = new HBox(10, emblem, brandTexts);
        brandBox.setAlignment(Pos.CENTER_LEFT);
        brandBox.setPadding(new Insets(0, 4, 10, 4));

        addSectionHeader("SUPERVISION");
        addNavButton(UiViewId.DASHBOARD, "▦  Dashboard", onNavigate);
        addNavButton(UiViewId.TOPOLOGY, "◈  Network Topology", onNavigate);
        addNavButton(UiViewId.NODES, "◫  Nodes Management", onNavigate);
        addNavButton(UiViewId.MONITORING, "◔  Monitoring", onNavigate);

        addSectionHeader("CHAOS & INTELLIGENCE");
        addNavButton(UiViewId.EXPERIMENTS, "⚡  Chaos Experiments", onNavigate);
        addNavButton(UiViewId.ANALYTICS, "📈  Advanced Analytics", onNavigate);
        addNavButton(UiViewId.TASKS, "⚙  Task Management", onNavigate);
        addNavButton(UiViewId.AI_ASSISTANT, "✦  AI Assistant", onNavigate);

        addSectionHeader("SYSTÈME");
        addNavButton(UiViewId.EVENT_LOGS, "☰  Event Logs", onNavigate);
        addNavButton(UiViewId.SECURITY, "🔒  Security Config", onNavigate);
        addNavButton(UiViewId.SETTINGS, "🛠  Settings", onNavigate);

        ScrollPane navScroll = new ScrollPane(navItemsBox);
        navScroll.setFitToWidth(true);
        navScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        navScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(navScroll, Priority.ALWAYS);

        Region spacer = new Region();
        spacer.setMinHeight(4);

        Label techFooter = new Label("Java 17 • UDP • RMI • JMS • ML");
        techFooter.setStyle("-fx-font-size: 10.5px; -fx-text-fill: #475569;");
        techFooter.setPadding(new Insets(6, 6, 0, 6));

        getChildren().addAll(brandBox, navScroll, spacer, techFooter);
        setActiveView(UiViewId.DASHBOARD);
    }

    private void addSectionHeader(String title) {
        Label lbl = new Label(title);
        lbl.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: #64748b;");
        lbl.setPadding(new Insets(8, 6, 2, 6));
        navItemsBox.getChildren().add(lbl);
    }

    private void addNavButton(UiViewId viewId, String label, Consumer<UiViewId> onNavigate) {
        Button btn = new Button(label);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.getStyleClass().add("nav-button");
        btn.setOnAction(e -> {
            setActiveView(viewId);
            if (onNavigate != null) {
                onNavigate.accept(viewId);
            }
        });
        buttons.put(viewId, btn);
        navItemsBox.getChildren().add(btn);
    }

    public void setActiveView(UiViewId activeId) {
        for (Map.Entry<UiViewId, Button> entry : buttons.entrySet()) {
            Button btn = entry.getValue();
            btn.getStyleClass().removeAll("nav-button", "nav-button-active");
            btn.getStyleClass().add(entry.getKey() == activeId ? "nav-button-active" : "nav-button");
        }
    }
}
