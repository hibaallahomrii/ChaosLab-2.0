package chaoslab.ui;

import javafx.animation.ScaleTransition;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

/**
 * Carte KPI affichant une statistique réelle du cluster avec animation discrète sur mise à jour.
 */
public final class KpiCardView extends VBox {

    private final Label valueLabel = new Label("0");
    private final Label subLabel = new Label();
    private String lastValue = "0";

    public KpiCardView(String title, String initialSub, String accentHex) {
        getStyleClass().add("kpi-card");
        setPadding(new Insets(12, 14, 12, 14));
        setSpacing(4);
        setMinWidth(145);
        setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(this, Priority.ALWAYS);

        DropShadow shadow = new DropShadow();
        shadow.setColor(Color.rgb(0, 0, 0, 0.35));
        shadow.setRadius(10);
        shadow.setOffsetY(3);
        setEffect(shadow);

        Region accentBar = new Region();
        accentBar.setPrefHeight(3);
        accentBar.setMaxWidth(Double.MAX_VALUE);
        accentBar.setStyle("-fx-background-color: " + accentHex + "; -fx-background-radius: 3;");

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("kpi-title");

        valueLabel.getStyleClass().add("kpi-value");
        valueLabel.setStyle("-fx-text-fill: " + accentHex + "; -fx-font-size: 24px; -fx-font-weight: bold;");

        subLabel.setText(initialSub);
        subLabel.getStyleClass().add("kpi-sub");

        getChildren().addAll(accentBar, titleLabel, valueLabel, subLabel);
    }

    public void setValue(String newValue, String newSub) {
        if (newSub != null) {
            subLabel.setText(newSub);
        }
        if (!newValue.equals(lastValue)) {
            lastValue = newValue;
            valueLabel.setText(newValue);
            ScaleTransition pulse = new ScaleTransition(Duration.millis(160), valueLabel);
            pulse.setFromX(1.0);
            pulse.setFromY(1.0);
            pulse.setToX(1.08);
            pulse.setToY(1.08);
            pulse.setAutoReverse(true);
            pulse.setCycleCount(2);
            pulse.play();
        }
    }
}
