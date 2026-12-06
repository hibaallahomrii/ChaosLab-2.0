package chaoslab.ui;

/**
 * Identifiants des onze vues accessibles depuis la barre latérale de ChaosLab 2.0.
 */
public enum UiViewId {
    DASHBOARD("Dashboard", "Vue globale temps réel du cluster, KPIs et cartes des nœuds"),
    TOPOLOGY("Network Topology", "Topologie distribuée du coordinateur, partitions et cinq nœuds"),
    NODES("Nodes Management", "Gestion détaillée des processus indépendants Node-1 à Node-5"),
    EXPERIMENTS("Chaos Experiments", "Orchestration avancée des pannes, latences, pertes et partitions"),
    MONITORING("Monitoring", "Courbes temps réel (latence, fréquence heartbeat, disponibilité)"),
    ANALYTICS("Advanced Analytics", "MTTD/MTTR, Isolation Forest (Smile) et évaluation des risques"),
    TASKS("Task Management", "Soumission de tâches, tolérance aux pannes et réaffectation automatique"),
    AI_ASSISTANT("AI Assistant", "Assistant IA factuel et recommandations soumises à validation humaine"),
    EVENT_LOGS("Event Logs", "Journal complet des événements JMS, RMI, ML, Tâches et Chaos"),
    SECURITY("Security Configuration", "État TLS (RMI/JMS/TCP), HMAC-SHA256 UDP et certificats"),
    SETTINGS("Settings", "Configuration des seuils du détecteur de pannes et endpoints");

    private final String title;
    private final String subtitle;

    UiViewId(String title, String subtitle) {
        this.title = title;
        this.subtitle = subtitle;
    }

    public String getTitle() {
        return title;
    }

    public String getSubtitle() {
        return subtitle;
    }
}
