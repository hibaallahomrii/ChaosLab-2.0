package chaoslab.ui;

import chaoslab.security.SecurityConfig;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Vue Security Configuration : affiche l'état réel de la sécurité (TLS RMI/JMS/TCP,
 * authentification HMAC-SHA256 UDP, anti-rejeu, présence certificats) sans jamais exposer de secrets.
 */
public final class SecurityPanel extends VBox {

    private final Label tlsBadge = new Label("INACTIF");
    private final Label hmacBadge = new Label("INACTIF");
    private final Label replayVal = new Label("30 000 ms");
    private final Label keystoreVal = new Label("Non configuré");
    private final Label truststoreVal = new Label("Non configuré");
    private final Label mutualTlsVal = new Label("Désactivé");
    private final Label jmsAuthVal = new Label("Désactivée");
    private final Label udpNoteVal = new Label("");

    public SecurityPanel() {
        setSpacing(14);

        HBox summaryRow = new HBox(12,
                createBadgeCard("Chiffrement TLS (RMI / JMS / TCP)", tlsBadge, "#38bdf8"),
                createBadgeCard("Signature UDP HMAC-SHA256", hmacBadge, "#22c55e"),
                createBadgeCard("Fenêtre Anti-Rejeu UDP", replayVal, "#a855f7")
        );

        VBox detailsPanel = new VBox(8);
        detailsPanel.getStyleClass().add("dark-panel");
        detailsPanel.setPadding(new Insets(16));
        Label title = new Label("Détails de la configuration sécurité active");
        title.getStyleClass().add("section-title");

        detailsPanel.getChildren().addAll(
                title,
                buildRow("KeyStore PKCS12 (CHAOSLAB_KEYSTORE_PATH)", keystoreVal),
                buildRow("TrustStore PKCS12 (CHAOSLAB_TRUSTSTORE_PATH)", truststoreVal),
                buildRow("Mutual TLS / Auth client (CHAOSLAB_TLS_CLIENT_AUTH)", mutualTlsVal),
                buildRow("Authentification ActiveMQ JMS (CHAOSLAB_JMS_USER)", jmsAuthVal),
                udpNoteVal
        );
        udpNoteVal.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 12px;");
        udpNoteVal.setWrapText(true);

        VBox guidePanel = new VBox(6);
        guidePanel.getStyleClass().add("dark-panel");
        guidePanel.setPadding(new Insets(16));
        Label guideTitle = new Label("Activation des certificats TLS & HMAC (développement local Windows)");
        guideTitle.getStyleClass().add("section-title");
        Label guideBody = new Label(
                "1. Exécutez : scripts\\generate-dev-certs.bat\n"
                        + "2. Définissez dans vos terminaux Coordinateur / Nœuds / UI :\n"
                        + "   set CHAOSLAB_TLS_ENABLED=true\n"
                        + "   set CHAOSLAB_KEYSTORE_PATH=certs\\chaoslab-keystore.p12\n"
                        + "   set CHAOSLAB_KEYSTORE_PASSWORD=<votre-mot-de-passe>\n"
                        + "   set CHAOSLAB_TRUSTSTORE_PATH=certs\\chaoslab-truststore.p12\n"
                        + "   set CHAOSLAB_TRUSTSTORE_PASSWORD=<votre-mot-de-passe>\n"
                        + "   set CHAOSLAB_HMAC_ENABLED=true\n"
                        + "   set CHAOSLAB_HMAC_SECRET=<votre-secret-hmac>\n"
                        + "3. Aucun secret ni mot de passe n'est stocké dans le code source ni renvoyé par l'API REST."
        );
        guideBody.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace; -fx-font-size: 11.5px; -fx-text-fill: #cbd5e1;");
        guideBody.setWrapText(true);
        guidePanel.getChildren().addAll(guideTitle, guideBody);

        getChildren().addAll(summaryRow, detailsPanel, guidePanel);
        updateSummary(SecurityConfig.getPublicStatusSummary());
    }

    public void updateSummary(SecurityConfig.SecurityStatusSummary s) {
        if (s == null) {
            return;
        }
        tlsBadge.setText(s.tlsEnabled() ? "ACTIF (TLS)" : "DÉSACTIVÉ (DEV)");
        tlsBadge.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: "
                + (s.tlsEnabled() ? "#22c55e;" : "#f59e0b;"));

        hmacBadge.setText(s.udpHmacEnabled()
                ? (s.hmacSecretConfigured() ? "ACTIF (HMAC-SHA256)" : "ACTIF SANS SECRET !")
                : "DÉSACTIVÉ");
        hmacBadge.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: "
                + (s.udpHmacEnabled() && s.hmacSecretConfigured() ? "#22c55e;" : "#f59e0b;"));

        replayVal.setText(s.antiReplayWindowMs() + " ms");
        keystoreVal.setText(s.keystoreConfigured() ? "Configuré (chemin masqué par sécurité)" : "Non configuré");
        truststoreVal.setText(s.truststoreConfigured() ? "Configuré (chemin masqué par sécurité)" : "Non configuré");
        mutualTlsVal.setText(s.mutualTlsRequired() ? "Activé (needClientAuth=true)" : "Optionnel / Désactivé");
        jmsAuthVal.setText(s.jmsCredentialsConfigured() ? "Activée (identifiants configurés via env)" : "Désactivée");
        udpNoteVal.setText("Note protocole UDP : " + s.udpSecurityNote());
    }

    private static HBox buildRow(String key, Label val) {
        Label k = new Label(key + " :");
        k.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 12.5px;");
        k.setPrefWidth(360);
        val.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 12.5px; -fx-font-weight: bold;");
        return new HBox(12, k, val);
    }

    private static VBox createBadgeCard(String title, Label valueLabel, String accentHex) {
        VBox box = new VBox(4);
        box.getStyleClass().add("kpi-card");
        box.setPadding(new Insets(12));
        HBox.setHgrow(box, Priority.ALWAYS);
        Label t = new Label(title);
        t.getStyleClass().add("kpi-title");
        valueLabel.setStyle("-fx-font-size: 19px; -fx-font-weight: bold; -fx-text-fill: " + accentHex + ";");
        box.getChildren().addAll(t, valueLabel);
        return box;
    }
}
