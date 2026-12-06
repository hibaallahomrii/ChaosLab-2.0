package chaoslab.ui;

import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.util.ChaosConfig;
import javafx.scene.Cursor;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Représentation graphique interactive du réseau distribué :
 * un coordinateur central relié aux 5 nœuds indépendants, affichant les états,
 * les partitions réseau, la latence et le risque prédit.
 */
public final class NetworkTopologyPane extends Pane {

    private final Circle coordinatorCircle;
    private final Text coordinatorText;
    private final Map<String, Line> linkLines = new HashMap<>();
    private final Map<String, Circle> nodeCircles = new HashMap<>();
    private final Map<String, Text> nodeLabels = new HashMap<>();
    private final Map<String, Text> stateLabels = new HashMap<>();

    private boolean coordinatorOnline = false;
    private String selectedNodeId = ChaosConfig.NODE_IDS.get(0);
    private List<NodeInfo> latestNodes = List.of();
    private Consumer<String> onNodeSelect;

    public NetworkTopologyPane() {
        setPrefSize(520, 360);
        setMinSize(360, 280);
        setStyle("-fx-background-color: #0f172a; -fx-border-color: #26354d; "
                + "-fx-border-radius: 10; -fx-background-radius: 10;");

        this.coordinatorCircle = new Circle(32, Color.web("#475569"));
        this.coordinatorCircle.setStroke(Color.web("#e2e8f0"));
        this.coordinatorCircle.setStrokeWidth(2);

        this.coordinatorText = new Text("Coordinateur");
        this.coordinatorText.setFont(Font.font("Segoe UI", FontWeight.BOLD, 12));
        this.coordinatorText.setFill(Color.web("#f8fafc"));

        for (String nodeId : ChaosConfig.NODE_IDS) {
            Line line = new Line();
            line.setStrokeWidth(2.6);
            line.setStrokeLineCap(StrokeLineCap.ROUND);
            line.setStroke(Color.web("#334155"));
            linkLines.put(nodeId, line);
            getChildren().add(line);
        }

        getChildren().addAll(coordinatorCircle, coordinatorText);

        for (String nodeId : ChaosConfig.NODE_IDS) {
            Circle circle = new Circle(23, Color.web("#64748b"));
            circle.setStroke(Color.web("#0f172a"));
            circle.setStrokeWidth(2);
            circle.setCursor(Cursor.HAND);
            circle.setOnMouseClicked(e -> {
                if (onNodeSelect != null) {
                    onNodeSelect.accept(nodeId);
                }
            });

            Text label = new Text(nodeId);
            label.setFont(Font.font("Segoe UI", FontWeight.BOLD, 11.5));
            label.setFill(Color.web("#f8fafc"));

            Text stateText = new Text("STOPPED");
            stateText.setFont(Font.font("Segoe UI", FontWeight.BOLD, 10));
            stateText.setFill(Color.web("#94a3b8"));

            nodeCircles.put(nodeId, circle);
            nodeLabels.put(nodeId, label);
            stateLabels.put(nodeId, stateText);
            getChildren().addAll(circle, label, stateText);
        }

        widthProperty().addListener((obs, o, n) -> layoutTopology());
        heightProperty().addListener((obs, o, n) -> layoutTopology());
        layoutTopology();
    }

    public void setOnNodeSelect(Consumer<String> onNodeSelect) {
        this.onNodeSelect = onNodeSelect;
    }

    public void updateState(boolean coordinatorOnline, String selectedNodeId, List<NodeInfo> nodes) {
        this.coordinatorOnline = coordinatorOnline;
        this.selectedNodeId = selectedNodeId;
        this.latestNodes = nodes == null ? List.of() : nodes;

        coordinatorCircle.setFill(coordinatorOnline ? Color.web("#0284c7") : Color.web("#475569"));
        coordinatorText.setText(coordinatorOnline ? "Coordinateur\n(RMI / UDP)" : "Coordinateur\n(Hors ligne)");

        Map<String, NodeInfo> byId = new HashMap<>();
        for (NodeInfo info : this.latestNodes) {
            byId.put(info.getNodeId(), info);
        }

        for (String nodeId : ChaosConfig.NODE_IDS) {
            NodeInfo info = byId.get(nodeId);
            NodeState state = info != null ? info.getState() : NodeState.STOPPED;
            boolean partitioned = info != null && info.isNetworkPartitioned();

            Circle circle = nodeCircles.get(nodeId);
            Line line = linkLines.get(nodeId);
            Text st = stateLabels.get(nodeId);

            Color stateColor = Color.web(NodeCardView.colorHexForState(state));
            circle.setFill(stateColor);
            if (nodeId.equals(selectedNodeId)) {
                circle.setStroke(Color.web("#38bdf8"));
                circle.setStrokeWidth(3.4);
            } else {
                circle.setStroke(Color.web("#0f172a"));
                circle.setStrokeWidth(1.8);
            }

            StringBuilder labelText = new StringBuilder(state.name());
            if (partitioned) {
                String grp = (info.getPartitionGroup() == null || info.getPartitionGroup().isBlank())
                        ? "Réseau KO"
                        : info.getPartitionGroup();
                labelText.append(" (").append(grp).append(')');
            } else if (info != null && info.getLatencyMs() >= 0.0 && state == NodeState.ACTIVE) {
                labelText.append(String.format(Locale.ROOT, " (%.0fms)", info.getLatencyMs()));
            }
            if (info != null && info.getActiveTaskCount() > 0) {
                labelText.append(" [").append(info.getActiveTaskCount()).append("T]");
            }
            st.setText(labelText.toString());
            st.setFill(stateColor);

            line.getStrokeDashArray().clear();
            if (!coordinatorOnline || state == NodeState.STOPPED) {
                line.setStroke(Color.web("#475569"));
                line.getStrokeDashArray().addAll(4.0, 6.0);
            } else if (state == NodeState.FAILED || partitioned) {
                line.setStroke(Color.web("#ef4444"));
                line.getStrokeDashArray().addAll(7.0, 6.0);
            } else if (state == NodeState.SUSPECT || (info != null && info.getSimulatedDelayMs() > 0)) {
                line.setStroke(Color.web("#f59e0b"));
                line.getStrokeDashArray().addAll(9.0, 4.0);
            } else if (state == NodeState.RECOVERING) {
                line.setStroke(Color.web("#3b82f6"));
                line.getStrokeDashArray().addAll(3.0, 4.0);
            } else {
                line.setStroke(Color.web("#22c55e"));
            }
        }
        layoutTopology();
    }

    private void layoutTopology() {
        double w = getWidth() > 0 ? getWidth() : getPrefWidth();
        double h = getHeight() > 0 ? getHeight() : getPrefHeight();

        double cx = w / 2.0;
        double cy = h / 2.0 + 4.0;
        double rx = Math.max(105.0, w * 0.34);
        double ry = Math.max(85.0, h * 0.32);

        coordinatorCircle.setCenterX(cx);
        coordinatorCircle.setCenterY(cy);
        coordinatorText.setX(cx - 36);
        coordinatorText.setY(cy + 44);

        int count = ChaosConfig.NODE_IDS.size();
        for (int i = 0; i < count; i++) {
            String nodeId = ChaosConfig.NODE_IDS.get(i);
            double angle = -Math.PI / 2.0 + (2.0 * Math.PI * i / count);
            double nx = cx + rx * Math.cos(angle);
            double ny = cy + ry * Math.sin(angle);

            Circle circle = nodeCircles.get(nodeId);
            Line line = linkLines.get(nodeId);
            Text label = nodeLabels.get(nodeId);
            Text st = stateLabels.get(nodeId);

            circle.setCenterX(nx);
            circle.setCenterY(ny);

            line.setStartX(cx);
            line.setStartY(cy);
            line.setEndX(nx);
            line.setEndY(ny);

            label.setX(nx - 21);
            label.setY(ny - 29);

            st.setX(nx - 34);
            st.setY(ny + 37);
        }
    }
}
