# Guide de Démonstration Jury — ChaosLab 2.0 (3 à 5 minutes)

Ce scénario guidé permet de démontrer en direct toutes les fonctionnalités réelles de **ChaosLab 2.0** sans aucune donnée simulée ou scriptée.

---

## 0. Préparation avant l'entrée du jury (30 secondes)

1. Ouvrez **2 terminaux CMD** à la racine du projet :
   - **Terminal 1 (Coordinateur) :**
     ```cmd
     mvn exec:java
     ```
     Attendez le message : `ChaosLab 2.0 Coordinateur SOA démarré et prêt !` (`UDP=9876`, `RMI=1099`, `JMS=61616`, `REST=8080`).
   - **Terminal 2 (Interface JavaFX) :**
     ```cmd
     mvn javafx:run
     ```
2. Vérifiez que la barre supérieure affiche **`RMI CONNECTED`** et **`JMS SUBSCRIBED`**.

---

## 1. Étape 1 — Lancement du cluster réel et Dashboard 2.0 (45 secondes)

1. Cliquez sur **« Start Simulation »** dans la barre supérieure.
2. Montrez sur le **Dashboard** :
   - Les 5 nœuds (`Node-1` à `Node-5`) passent à **`ACTIVE`** avec leurs **PID système OS distincts** (5 véritables JVM).
   - Les indicateurs temps réel : Disponibilité, MTTD/MTTR, Anomalies ML, Tâches réaffectées.
3. Ouvrez brièvement **Cluster Topology** (vue topologie interactive, cliquez sur `Node-3`) puis **Monitoring & Charts** (les 4 graphiques temps réel : latence UDP, cadence des heartbeats, disponibilité, cumul des pannes + table SQLite).

---

## 2. Étape 2 — Tolérance aux pannes réelle sur les Tâches Distribuées (60 secondes)

1. Ouvrez la vue **Task Management** :
   - Expliquez la garantie affichée : `at-least-once` avec `attemptId` unique par tentative et déduplication.
   - Cliquez sur **« Soumettre lot démo (nœuds actifs) »** (5 tâches réparties sur `Node-1`..`Node-5`).
   - Soumettez éventuellement une tâche ciblée sur `Node-3` avec une clé de déduplication (ex: `facture-42`), puis cliquez une 2e fois pour montrer qu'aucun doublon n'est créé.
2. Pendant que la tâche sur `Node-3` est en cours (`RUNNING`), allez sur **Chaos Experiments** (ou **Dashboard** → carte `Node-3`) :
   - Sélectionnez **`Node-3`** dans le menu déroulant et cliquez sur **« Exécuter Scénario 1 : Arrêt Processus »** (`stopNode("Node-3")`).
3. Observez en direct :
   - Le processus OS de `Node-3` est stoppé (`PID` disparaît).
   - `Node-3` passe **`ACTIVE` → `SUSPECT` (3s) → `FAILED` (5s)** (événements publiés sur JMS + persistés dans SQLite).
   - Revenez dans **Task Management** : la tâche portée par `Node-3` est **automatiquement réaffectée** (`TASK-...-ATT-2`) sur un nœud `ACTIVE` sain et termine à **`COMPLETED (100%)`** !

---



## 3. Étape 3 — Machine Learning (Isolation Forest) & Assistant IA avec Contrôle Humain (60 secondes)

1. Ouvrez **Analytics & ML** :
   - Montrez le score de risque transparent (`LOW` / `MEDIUM` / `HIGH` / `CRITICAL`) et les facteurs explicatifs sur `Node-3`.
   - Cliquez sur **« Amorcer sur jeu synthétique (Démo) »** (ou « Entraîner sur observations réelles » si >= 25 échantillons collectés) puis **« Évaluer (Benchmark synthétique) »** pour afficher `Precision`, `Recall`, `F1-score`, `Accuracy` avec l'avertissement méthodologique explicite.
2. Ouvrez **AI Assistant** :
   - Montrez l'indicateur de mode (*Mode Démonstration Local* ou *API externe* si `CHAOSLAB_AI_API_KEY` est configurée).
   - Cliquez sur la question rapide **« Que recommandes-tu ? »** (ou **« Pourquoi un nœud a échoué ? »**).
   - Montrez la réponse factuelle basée sur l'état réel de `Node-3` et des tâches.
   - Dans la colonne **Recommandations actionnables**, montrez une recommandation `RESTORE_NODE → Node-3` en attente (`PENDING`) : aucune action critique n'a été exécutée toute seule.
   - Cliquez sur **« ✓ Accepter et exécuter »** : `Node-3` redémarre un véritable processus JVM (`RECOVERING → ACTIVE`) !

---


## 4. Étape 4 — Ingénierie Chaos avancée, Sécurité & API REST SOA (45 secondes)

1. Dans **Chaos Experiments → Orchestration Avancée** :
   - Choisissez `Node-2`, scénario **`NETWORK_DELAY`** (latence 750 ms, durée 6000 ms, auto-restore coché) et lancez l'expérience, puis montrez le bouton **« ⛔ ARRÊT D'URGENCE CHAOS »** qui restaure immédiatement toutes les perturbations actives.
2. Ouvrez **Security Config** :
   - Expliquez TLS (RMI / ActiveMQ SSL / TCP contrôle), la signature UDP **HMAC-SHA256** et la fenêtre anti-rejeu (30 000 ms) sans aucun secret exposé.
3. Dans un 3e terminal, exécutez 2 requêtes REST SOA en direct :
   ```cmd
   curl http://127.0.0.1:8080/api/health
   curl http://127.0.0.1:8080/api/ml/risks
   curl http://127.0.0.1:8080/api/tasks/summary
   ```

---


## Points clés à souligner devant le jury
- **5 vraies JVM indépendantes** (`NodeMain` pur JDK 17) avec mesures système et pannes réelles.
- **Zéro donnée fictive** : les graphiques, MTTD/MTTR, scores ML, réponses IA et endpoints REST consomment uniquement l'état réel du `CoordinatorEngine`.
- **Sécurité & Gouvernance** : TLS/HMAC activables via environnement sans mot de passe codé en dur, et **Human-in-the-Loop** obligatoire sur l'assistant IA.


