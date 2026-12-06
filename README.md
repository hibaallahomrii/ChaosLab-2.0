# ChaosLab 2.0 — Plateforme intelligente de supervision et tolérance aux pannes des systèmes distribués

## 1. Présentation générale

**ChaosLab 2.0** étend le cœur distribué de ChaosLab (**5 processus JVM indépendants `Node-1` à `Node-5`**, **heartbeats UDP**, **Java RMI**, **JMS Apache ActiveMQ** et **canal de contrôle TCP**) pour former une plateforme complète **SOA, résiliente, observable, prédictive et sécurisée** :

- **Architecture SOA & API REST (Spring Boot 3.3.5)** partageant le véritable `CoordinatorEngine` en mémoire : aucun endpoint fictif.
- **Supervision temps réel & Persistance SQLite (`data/chaoslab.db`)** : latence UDP, taux de perte, CPU/RAM réels JVM/OS, MTTD, MTTR, historique des échantillons et des incidents.
- **Machine Learning embarqué (Smile 3.1.1 — Isolation Forest)** : détection d'anomalies multidimensionnelle non supervisée + moteur transparent de score de risque (`LOW`, `MEDIUM`, `HIGH`, `CRITICAL`) et modèle persisté localement (`data/models/isolation-forest.model`).
- **Tolérance aux pannes & Exécution de tâches distribuées** : soumission et suivi de tâches réelles exécutées sur les 5 nœuds JVM, réaffectation automatique vers un nœud `ACTIVE` lors d'un passage à `FAILED`, prévention des doubles exécutions (`at-least-once` avec `attemptId` unique et clé de déduplication).
- **Assistant IA explicable & Contrôle Humain (Human-in-the-Loop)** : diagnostic factuel basé sur l'état réel du cluster (mode API OpenAI-compatible via `CHAOSLAB_AI_API_KEY` ou **Mode Démo Local** sans clé externe) et file de recommandations avec approbation explicite (`Accepter` / `Refuser`).
- **Cybersécurité transport & datagrammes** : TLS/SSL optionnel sur Java RMI, ActiveMQ JMS (`ssl://`) et canal TCP de contrôle, plus signature **HMAC-SHA256** et fenêtre anti-rejeu (30 s) sur les datagrammes UDP.
- **Ingénierie Chaos avancée (8 scénarios)** : arrêt processus, perte réseau, latence injectée, perte partielle de paquets UDP, partition réseau, panne intermittente, récupération automatique/planifiée et **Arrêt d'urgence (`emergency-stop`)**.
- **Interface JavaFX 2.0 à 11 vues** (thème sombre moderne) et **déploiement Docker Compose** multi-conteneurs.

---


## 2. Limite théorique fondamentale (Systèmes distribués asynchrones)

> **Rappel fondamental :** Dans un système asynchrone, l'absence de réception d'un heartbeat UDP pendant un délai $T$ **ne permet jamais de prouver** si le nœud distant a réellement crashé ou si le réseau subit une coupure/congestion/perte de paquets.
>
> ChaosLab distingue donc `ACTIVE` → `SUSPECT` (défaut `3 000 ms`) → `FAILED` (défaut `5 000 ms`) → `RECOVERING` → `ACTIVE`, et illustre concrètement cette ambiguïté via les scénarios *Arrêt Processus* vs *Perte Réseau* / *Partition*.

---


## 3. Architecture ChaosLab 2.0 (Mermaid)

```mermaid
flowchart TB
    UI["Interface Graphique JavaFX 17<br/>(ChaosLabUiMain — 11 Vues)"]
    REST["API REST & Contrats SOA Spring Boot<br/>Port 8080 (/api/*)"]
    DOCKER["Clients externes / cURL / Docker"]

    subgraph COORD_JVM["Coordinateur Central (CoordinatorMain)"]
        RMI["Java RMI Registry (Port 1099)<br/>[TLS optionnel]"]
        ENGINE["CoordinatorEngine<br/>FailureDetectorService + SimulationManager"]
        UDP_RX["Récepteur UDP (Port 9876)<br/>[HMAC-SHA256 + Anti-Rejeu]"]
        JMS["Broker ActiveMQ JMS (Port 61616)<br/>Topic: chaoslab.events [SSL optionnel]"]
        MON["MonitoringHistoryService<br/>MTTD / MTTR / Télémétrie"]
        ML["RiskAssessmentEngine<br/>Smile Isolation Forest (Pure Java)"]
        TASKS["TaskManagementService<br/>Réaffectation auto & Déduplication"]
        AI["ChaosLabAIAssistant & AIRecommendationService<br/>(API externe ou Démo Local + Human-in-the-Loop)"]
        CHAOS["ChaosExperimentEngine<br/>8 Scénarios + Arrêt d'urgence"]
        SQLITE[("Base SQLite<br/>data/chaoslab.db")]
        MODELFILE[("Modèle ML sérialisé<br/>data/models/isolation-forest.model")]
    end

    N1["JVM Node-1<br/>(NodeMain pur JDK 17, TCP 9901)"]
    N2["JVM Node-2<br/>(NodeMain pur JDK 17, TCP 9902)"]
    N3["JVM Node-3<br/>(NodeMain pur JDK 17, TCP 9903)"]
    N4["JVM Node-4<br/>(NodeMain pur JDK 17, TCP 9904)"]
    N5["JVM Node-5<br/>(NodeMain pur JDK 17, TCP 9905)"]

    UI -- "RMI (+ TLS opt.)" --> RMI --> ENGINE
    JMS -- "JMS Topic temps réel" --> UI
    DOCKER --> REST --> ENGINE

    ENGINE <--> MON --> SQLITE
    ENGINE <--> ML --> MODELFILE
    ML --> SQLITE
    ENGINE <--> TASKS --> SQLITE
    ENGINE <--> AI --> SQLITE
    ENGINE <--> CHAOS --> SQLITE
    ENGINE --> JMS

    N1 & N2 & N3 & N4 & N5 -- "Heartbeats UDP + CPU/RAM + HMAC opt." --> UDP_RX --> ENGINE
    ENGINE -. "Contrôle TCP (+ TLS opt.) :<br/>Chaos & Tâches" .-> N1 & N2 & N3 & N4 & N5
```

> **Isolation stricte de `NodeMain` :** Les processus `Node-1` à `Node-5` (`chaoslab.app.NodeMain`) dépendent **uniquement du JDK 17 standard** (`chaoslab.node`, `chaoslab.udp`, `chaoslab.model`, `chaoslab.util`, `chaoslab.security`). Ils ne chargent ni Spring Boot, ni SQLite, ni Smile, ni Jackson.

---

## 4. Technologies et versions

| Technologie | Version | Rôle exact dans ChaosLab 2.0 |
| --- | --- | --- |
| **Java OpenJDK Temurin** | 17 | Exécution du coordinateur, de l'UI et des 5 processus JVM indépendants |
| **JavaFX (`javafx-controls`)** | 17.0.12 | Client desktop 11 vues (Dashboard, Topologie, Monitoring Charts, ML, Tâches, IA, Chaos, Sécurité...) |
| **Spring Boot Web** | 3.3.5 | Exposition de l'API REST SOA et sérialisation JSON (Jackson + Logback SLF4J unifié) |
| **Apache ActiveMQ (`jakarta.jms`)** | 6.1.5 | Broker JMS embarqué (`tcp://` ou `ssl://`) + diffusion temps réel sur `chaoslab.events` |
| **SQLite JDBC (`sqlite-jdbc`)** | 3.47.2.0 | Persistance mono-fichier (échantillons, incidents, tâches, recommandations IA, expériences Chaos) |
| **Smile Core (`smile-core`)** | 3.1.1 | Détection d'anomalies non supervisée **Isolation Forest** 100 % Java |
| **Java RMI & UDP / TCP** | JDK 17 | Heartbeats UDP, contrôle distant RMI, canal de contrôle TCP (avec TLS/HMAC optionnels) |
| **Docker & Compose** | Compose v2 | Déploiement multi-conteneurs (`coordinator` + `node-1`..`node-5`) |
| **JUnit 5 & Spring Boot Test** | 5.10.2 / 3.3.5 | Tests unitaires et d'intégration end-to-end |

---

## 5. Prérequis et commandes de compilation / tests (Windows CMD / PowerShell)

### Prérequis
- Windows 10/11 64 bits (ou Linux/macOS pour les scripts `.sh` et Docker)
- **JDK 17** (`java -version`)
- **Apache Maven 3.10+** (`mvn -version`)

### Compilation et exécution des tests

```cmd
mvn clean compile
mvn test
```

> La phase `process-classes` copie automatiquement les dépendances dans `target\lib\`.

---

## 6. Procédure de lancement en local (Windows CMD)

### Terminal 1 — Démarrer le Coordinateur (UDP + RMI + JMS + REST + SQLite + ML + Tâches + IA)
```cmd
mvn exec:java
```
*(Ou après compilation : `scripts\start-coordinator.bat`)*

### Terminal 2 — Démarrer l'Interface Graphique JavaFX (11 vues)
```cmd
mvn javafx:run
```
*(Ou après compilation : `scripts\start-ui.bat`)*

### Terminal 3 (optionnel) — Démarrer les 5 nœuds manuellement
Vous pouvez démarrer les 5 processus soit directement depuis le bouton **Démarrer la simulation** de l'interface JavaFX (ou `POST /api/nodes/start`), soit manuellement dans des terminaux séparés :
```cmd
java -cp "target\classes" chaoslab.app.NodeMain Node-1
java -cp "target\classes" chaoslab.app.NodeMain Node-2
java -cp "target\classes" chaoslab.app.NodeMain Node-3
java -cp "target\classes" chaoslab.app.NodeMain Node-4
java -cp "target\classes" chaoslab.app.NodeMain Node-5
```
*(Ou via `scripts\start-5-nodes.bat`)*

---


## 7. API REST SOA complète (`/api/*` sur port `8080`)

| Catégorie | Méthode & Route | Description |
| --- | --- | --- |
| **Santé** | `GET /api/health` | État du coordinateur, ports UDP/RMI/REST, statut JMS, nœuds actifs |
| **Nœuds** | `GET /api/nodes` • `GET /api/nodes/{id}` | Liste et état détaillé (télémétrie, ML, tâches) des nœuds |
| **Contrôle nœuds** | `POST /api/nodes/start` • `POST /api/nodes/stop` | Démarre / arrête les 5 processus JVM |
| **Contrôle ciblé** | `POST /api/nodes/{id}/start` • `/stop` • `/restart` • `/restore` • `/network-loss` | Contrôle individuel d'un nœud sans redémarrer les autres |
| **Supervision** | `GET /api/monitoring/snapshot` • `/events` • `/failures` | Snapshot cluster et événements récents |
| **Historique & SLA** | `GET /api/monitoring/metrics` • `/incidents` • `/mttd-mttr` | Télémétrie SQLite, incidents persistés, MTTD/MTTR moyens |
| **Seuils détecteur** | `GET /api/monitoring/config` • `PUT /api/monitoring/config` • `GET /policy` | Lecture / mise à jour dynamique (`heartbeatIntervalMs`, `suspectThresholdMs`, `failedThresholdMs`) |
| **Analytique** | `GET /api/analytics/summary` • `GET /api/analytics/nodes` | Disponibilité, charge, anomalies, risques et tâches cluster/nœuds |
| **Machine Learning** | `GET /api/ml/status` • `/anomalies` • `/risks` • `/history` | État du modèle Isolation Forest, scores et risques par nœud |
| **Entraînement ML** | `POST /api/ml/train/real` • `POST /api/ml/train/demo` • `GET /api/ml/evaluate` | Entraînement réel / démo synthétique et métriques Precision / Recall / F1 |
| **Tâches distribuées** | `GET /api/tasks` • `GET /api/tasks/summary` • `POST /api/tasks/submit` • `POST /api/tasks/demo-batch` • `POST /api/tasks/{id}/cancel` | Soumission, lot démo, suivi des tentatives (`attemptId`), réaffectation auto et annulation |
| **Assistant IA** | `GET /api/ai/status` • `POST /api/ai/ask` • `GET /api/ai/history` | Statut fournisseur, diagnostic conversationnel factuel |
| **Recommandations IA** | `GET /api/ai/recommendations` • `POST /api/ai/recommendations/refresh` • `/{id}/accept` • `/{id}/reject` | Validation humaine obligatoire avant toute exécution |
| **Chaos avancé** | `GET /api/chaos/types` • `GET /api/chaos/history` • `POST /api/chaos/start` • `POST /api/chaos/emergency-stop` | 8 scénarios planifiés + arrêt d'urgence global |
| **Sécurité** | `GET /api/security/status` | État public TLS / HMAC / anti-rejeu (aucun secret exposé) |

---

## 8. Configuration Optionnelle : Sécurité TLS/HMAC & Assistant IA Externe

### A. Activation TLS (RMI / JMS / TCP) + Signature UDP HMAC-SHA256
1. Générez un keystore et un truststore PKCS12 locaux via le JDK (`keytool`) :
   ```cmd
   scripts\generate-dev-certs.bat
   ```
   *(Sous Linux/macOS : `bash scripts/generate-dev-certs.sh`)*
2. Copiez `.env.example` ou `config\security.properties.example` et exportez les variables dans **chaque terminal** (Coordinateur, UI, Nœuds) :
   ```cmd
   set CHAOSLAB_TLS_ENABLED=true
   set CHAOSLAB_KEYSTORE_PATH=certs\chaoslab-keystore.p12
   set CHAOSLAB_KEYSTORE_PASSWORD=<votre-mot-de-passe>
   set CHAOSLAB_TRUSTSTORE_PATH=certs\chaoslab-truststore.p12
   set CHAOSLAB_TRUSTSTORE_PASSWORD=<votre-mot-de-passe>
   set CHAOSLAB_HMAC_ENABLED=true
   set CHAOSLAB_HMAC_SECRET=<votre-secret-hmac-32-caracteres>
   ```
> **Transparence protocole UDP :** TLS sécurise Java RMI, ActiveMQ JMS (`ssl://`) et les canaux TCP de contrôle, mais ne chiffre pas les datagrammes UDP bruts. En complément, chaque datagramme UDP est signé par **HMAC-SHA256** et protégé contre le rejeu via horodatage (`CHAOSLAB_ANTI_REPLAY_WINDOW_MS=30000`).

### B. Configuration d'un LLM externe (OpenAI-compatible)
Sans clé API, l'assistant fonctionne immédiatement en **Mode Démonstration Local** (moteur de diagnostic contextuel factuel lisant `ClusterContext`). Pour connecter un fournisseur externe (OpenAI, endpoint compatible OpenRouter/Ollama, etc.) :
```cmd
set CHAOSLAB_AI_API_KEY=<votre-cle-api>
set CHAOSLAB_AI_API_URL=https://api.openai.com/v1/chat/completions
set CHAOSLAB_AI_MODEL=gpt-4o-mini
```

---

## 9. Déploiement Docker (Coordinateur + 5 Nœuds)

Les Dockerfiles se trouvent dans `docker/` (`Dockerfile.coordinator`, `Dockerfile.node`, `Dockerfile.rest`) :
- `docker/Dockerfile.node` copie uniquement les classes compilées JDK 17 du nœud (image légère).
- Le coordinateur persiste SQLite et les modèles ML dans le volume `chaoslab-data`.

```cmd
docker compose up --build
```
Vérification :
```cmd
curl http://127.0.0.1:8080/api/health
curl http://127.0.0.1:8080/api/nodes
```

---


## 10. Notes méthodologiques et limites assumées

1. **Modèle Machine Learning (Isolation Forest) :** Au premier lancement, le modèle démarre en phase d'apprentissage (`LEARNING`) jusqu'à collecter 25 observations réelles (`POST /api/ml/train/real`). Un jeu synthétique explicite (`POST /api/ml/train/demo`) permet de démontrer immédiatement l'inférence et l'évaluation (`Precision`, `Recall`, `F1`), mais ces scores ne reflètent que le benchmark synthétique tant que des incidents réels prolongés n'ont pas été collectés.
2. **Garantie d'exécution des tâches :** `TaskManagementService` fournit une sémantique **`at-least-once` avec déduplication** (`taskId`, `attemptId` par tentative, clé métier de déduplication, `maxRetries=3`), sans protocole transactionnel distribué 2PC.
3. **Sûreté de l'Assistant IA :** L'IA ne déclenche **jamais** d'action critique automatiquement (`stop`, `restart`, `isolate`, etc.) ; toute action passe par une recommandation explicite soumise au bouton humain **« Accepter et exécuter »** ou **« Refuser »**.

---


## 11. Documentation complémentaire

- Audit technique et architecture détaillée : [CHAOSLAB_2_AUDIT.md](CHAOSLAB_2_AUDIT.md)
- Script guidé de soutenance (3–5 min) : [CHAOSLAB_2_DEMO_GUIDE.md](CHAOSLAB_2_DEMO_GUIDE.md)
