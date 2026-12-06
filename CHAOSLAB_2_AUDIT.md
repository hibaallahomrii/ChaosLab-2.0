# CHAOSLAB 2.0 — Rapport d'Audit Technique & État d'Architecture

**Projet :** ChaosLab → ChaosLab 2.0 (*Intelligent Distributed Systems Monitoring, Prediction and Resilience Platform*)  
**Date de mise à jour :** 2026-12-06  
**Périmètre inspecté :** `pom.xml`, `src/main/java/chaoslab/**`, `src/main/resources/**`, `src/test/java/**`, `scripts/**`, `README.md`

---

## 1. État de l'architecture existante avant les phases 2 à 9

### 1.1 Socle distribué & Phase 1 SOA déjà en place
- **Java 17 (OpenJDK Temurin)**, **Maven**, **JavaFX `17.0.12`**, **Apache ActiveMQ `6.1.5` (`jakarta.jms`)**, **Spring Boot `3.3.5`** (`spring-boot-starter-web`, `spring-boot-starter-test`).
- **Cinq processus JVM indépendants (`chaoslab.app.NodeMain`)** pilotables individuellement via canal TCP (`9901–9905`) et émettant des heartbeats UDP (`9876`).
- **Détecteur de pannes déterministe (`FailureDetectorService`)** avec machine à états complète : `STOPPED`, `ACTIVE`, `SUSPECT`, `FAILED`, `RECOVERING`, et récupération individuelle vérifiée (`NodeRecoveryIntegrationTest`).
- **Couche Java RMI (`CoordinatorService`, `CoordinatorServiceImpl`, `RmiRegistryManager`)** sur le port `1099`.
- **Couche JMS Pub/Sub (`JmsBrokerManager`, `JmsEventPublisher`, `JmsEventSubscriber`)** sur `tcp://127.0.0.1:61616` (Topic `chaoslab.events`).
- **Couche SOA & API REST (`chaoslab.soa.*`, `chaoslab.api.*`, `CoordinatorMain`)** :
  - `NodeManagementService` / `NodeManagementController` (`/api/nodes/**`)
  - `MonitoringService` / `MonitoringController` (`/api/monitoring/**`)
  - `FailureDetectionService`
  - `AnalyticsService` / `AnalyticsController` (`/api/analytics/**`)
  - `HealthController` (`/api/health`)
- **Interface JavaFX sombre (`ChaosLabController`, `chaoslab-dark.css`)** avec 7 vues initiales (`Dashboard`, `Network Topology`, `Nodes Management`, `Chaos Experiments`, `Monitoring`, `Event Logs`, `Settings`), et sélection de nœuds corrigée dans `Chaos Experiments`.
- **Base de tests validée :** 11 tests existants (`HeartbeatCodecTest`, `FailureDetectorServiceTest`, `DistributedProtocolsTest`, `SoaRestIntegrationTest`, `NodeRecoveryIntegrationTest`).

### 1.2 Contraintes structurelles critiques à préserver
1. **Indépendance de `NodeMain` :** `NodeProcessManager` lance les nœuds avec `-cp target/classes` sans jars externes ; les packages `chaoslab.node`, `chaoslab.udp`, `chaoslab.model`, `chaoslab.util` et les utilitaires sécurité côté nœud doivent rester **100 % JDK 17 pur**.
2. **Rétrocompatibilité RMI & REST :** conserver toutes les signatures existantes de `CoordinatorService`, `NodeInfo`, `ApiResponse`, `ClusterAnalyticsDto`, `NodeAnalyticsDto`.
3. **Unicité du binding SLF4J :** conserver `logback-classic` apporté par Spring Boot Web et ne pas réintroduire `slf4j-simple`.
4. **Hôtes dynamiques pour Docker :** remplacer les adresses codées en dur (`127.0.0.1`) par une configuration pilotée par variables d'environnement et résolution dynamique des hôtes de nœuds.

---

## 2. Roadmap d'implémentation ChaosLab 2.0 (Phases 2 à 9)

| Phase | Composants & packages | Critères de vérification |
| --- | --- | --- |
| **Phase 2 — Monitoring avancé & SQLite** | `chaoslab.persistence` (`SqlitePersistenceManager`, `IncidentRecord`), `chaoslab.monitoring` (`NodeMetricSample`, `MonitoringHistoryService`), latence/pertes/MTTD/MTTR/CPU/RAM réels dans `FailureDetectorService` & `ChaosNodeAgent`, nouveaux endpoints `/api/monitoring/**` & `/api/analytics/**`. | `AnalyticsAndPersistenceTest` (calculs MTTD/MTTR et persistance SQLite après redémarrage). |
| **Phase 3 — Machine Learning (`smile-core`)** | `chaoslab.ml` (`FeatureVector`, `IsolationForestDetector` basé sur `smile.anomaly.IsolationForest`, `SyntheticDemoDataset`, `RiskAssessmentEngine`, `AnomalyDetectionResult`, `NodeRiskAssessment`), REST `/api/ml/**`. | `IsolationForestAndRiskTest` (détection d'anomalie + niveaux de risque + statut d'apprentissage). |
| **Phase 4 — Fault Tolerance & Tâches** | `chaoslab.task` (`DistributedTask`, `TaskAttempt`, `TaskStatus`, `TaskType`, `TaskManagementService`), exécution réelle de tâches dans `ChaosNodeAgent`/`NodeControlChannel`, réaffectation automatique sur `FAILED`, déduplication `at-least-once`, REST `/api/tasks/**`. | `TaskReassignmentIntegrationTest` (exécution + panne + réaffectation + anti-doublon). |
| **Phase 5 — Intelligence Artificielle** | `chaoslab.ai` (`AIProvider`, `AIProviderConfig`, `HttpOpenAiCompatibleProvider`, `DemoRuleBasedAIProvider`, `ClusterContextBuilder`, `AIRecommendation`, `AIRecommendationService`, `ChaosLabAIAssistant`), validation humaine obligatoire (Accept/Reject), REST `/api/ai/**`. | `AiAssistantServiceTest` (contexte réel, mode démo explicite, approbation manuelle). |
| **Phase 6 — Sécurité SSL/TLS & HMAC** | `chaoslab.security` (`SecurityConfig`, `HmacSigner`, `TlsContextFactory`, `RmiSslSocketFactoryProvider`), protection UDP HMAC-SHA256 + anti-rejeu, TLS optionnel pour RMI, ActiveMQ `ssl://` et TCP `NodeControlChannel`, scripts `generate-dev-certs.*`. | `SecurityProtocolTest` (HMAC valide/altéré/rejeu + TLS RMI & ActiveMQ sur certificats de test). |
| **Phase 7 — Chaos Engineering avancé** | `chaoslab.simulation` (`ChaosExperimentType` 8 scénarios, `ChaosExperimentConfig`, `ChaosExperimentRun`, `ChaosExperimentEngine`), délai/perte de paquets/partition réels dans `ChaosNodeAgent`, bouton `Emergency Stop`, REST `/api/chaos/**`. | `ChaosExperimentEngineTest` (délai, perte de paquets, partition, arrêt d'urgence). |
| **Phase 8 — Docker & Déploiement** | `docker/Dockerfile.coordinator`, `docker/Dockerfile.node`, `docker/Dockerfile.rest`, `docker-compose.yml`, `.env.example`, configuration `ChaosConfig` multi-hôtes. | Cohérence des ports, variables d'environnement, volumes SQLite et healthchecks. |
| **Phase 9 — UI 11 vues, Tests & Guides** | 4 nouvelles vues JavaFX (`Advanced Analytics`, `Task Management`, `AI Assistant`, `Security Configuration`), enrichissement `Dashboard`, `Network Topology` (partitions), `Monitoring` (graphiques JavaFX), `Chaos Experiments` (8 scénarios + Emergency Stop), `NodeCardView` / `NodeDetailsDialog`, `README.md` complet & `CHAOSLAB_2_DEMO_GUIDE.md`. | Revue statique complète + exécution sous Windows via `mvn clean test` et `mvn javafx:run`. |
