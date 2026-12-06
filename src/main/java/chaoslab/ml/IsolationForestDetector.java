package chaoslab.ml;

import chaoslab.util.ChaosLogger;
import smile.anomaly.IsolationForest;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Détecteur d'anomalies basé sur l'algorithme Isolation Forest de la bibliothèque Smile ({@code smile-core:3.1.1}).
 *
 * <p>Choix technique documenté : Smile {@link IsolationForest} est 100 % Java 17 natif, léger,
 * sérialisable et ne nécessite aucun serveur Python externe ni processus supplémentaire pour la soutenance.
 */
public final class IsolationForestDetector {

    public static final int MIN_REAL_TRAINING_SAMPLES = 15;
    public static final double DEFAULT_ANOMALY_THRESHOLD = 0.58;
    private static final int MAX_TRAINING_BUFFER = 400;

    private final Deque<double[]> realTrainingSamples = new ConcurrentLinkedDeque<>();
    private final AtomicInteger modelVersionCounter = new AtomicInteger(0);
    private final Path modelsDir;
    private final double anomalyThreshold;

    private volatile IsolationForest model;
    private volatile String modelVersion = "untrained";
    private volatile TrainingSource trainingSource = TrainingSource.NONE;
    private volatile long lastTrainedAtMs = 0L;

    public IsolationForestDetector(Path modelsDir) {
        this(modelsDir, DEFAULT_ANOMALY_THRESHOLD);
    }

    public IsolationForestDetector(Path modelsDir, double anomalyThreshold) {
        this.modelsDir = modelsDir;
        this.anomalyThreshold = anomalyThreshold;
    }

    public synchronized void recordObservation(FeatureVector vector, long expectedIntervalMs) {
        if (vector == null) {
            return;
        }
        // Apprend en priorité sur des observations saines pour modéliser le régime nominal
        if ("ACTIVE".equals(vector.previousState()) && vector.missingHeartbeatCount() <= 1L) {
            realTrainingSamples.addLast(vector.toModelFeatures(expectedIntervalMs));
            while (realTrainingSamples.size() > MAX_TRAINING_BUFFER) {
                realTrainingSamples.pollFirst();
            }
        }
        // Auto-entraînement initial dès que suffisamment d'échantillons réels ont été collectés
        if (model == null && realTrainingSamples.size() >= MIN_REAL_TRAINING_SAMPLES) {
            trainOnRealObservationsInternal();
        }
    }

    public synchronized ModelStatus trainOnRealObservations() {
        if (realTrainingSamples.size() < MIN_REAL_TRAINING_SAMPLES) {
            return getStatus();
        }
        trainOnRealObservationsInternal();
        return getStatus();
    }

    private void trainOnRealObservationsInternal() {
        double[][] matrix = realTrainingSamples.toArray(new double[0][]);
        if (!hasVariation(matrix)) {
            return;
        }
        this.model = IsolationForest.fit(matrix);
        int ver = modelVersionCounter.incrementAndGet();
        this.modelVersion = "iforest-real-v" + ver;
        this.trainingSource = TrainingSource.REAL_CLUSTER_OBSERVATIONS;
        this.lastTrainedAtMs = System.currentTimeMillis();
        saveCurrentModelQuietly();
        ChaosLogger.info("ML-IsolationForest", "Modèle entraîné sur " + matrix.length
                + " observations réelles (" + modelVersion + ")");
    }

    /**
     * Entraîne le modèle sur le petit jeu synthétique de démonstration (explicitement marqué comme synthétique).
     */
    public synchronized ModelStatus trainWithSyntheticDemoDataset() {
        double[][] syntheticMatrix = SyntheticDemoDataset.buildSyntheticNormalTrainingSet();
        this.model = IsolationForest.fit(syntheticMatrix);
        int ver = modelVersionCounter.incrementAndGet();
        this.modelVersion = "iforest-demo-synth-v" + ver;
        this.trainingSource = TrainingSource.SYNTHETIC_DEMO_DATASET;
        this.lastTrainedAtMs = System.currentTimeMillis();
        saveCurrentModelQuietly();
        ChaosLogger.info("ML-IsolationForest", "Modèle entraîné sur le jeu synthétique de démonstration (" + modelVersion + ")");
        return getStatus();
    }

    public AnomalyDetectionResult score(FeatureVector vector, long expectedIntervalMs) {
        IsolationForest currentModel = this.model;
        long now = System.currentTimeMillis();
        if (currentModel == null) {
            return new AnomalyDetectionResult(
                    vector.nodeId(),
                    now,
                    -1.0,
                    "LEARNING",
                    List.of("Collecte en cours (" + realTrainingSamples.size() + "/" + MIN_REAL_TRAINING_SAMPLES + " échantillons)"),
                    modelVersion,
                    "Modèle en phase d'apprentissage — confiance limitée jusqu'à " + MIN_REAL_TRAINING_SAMPLES + " échantillons réels."
            );
        }

        double[] features = vector.toModelFeatures(expectedIntervalMs);
        double score = currentModel.score(features);
        boolean anomaly = score >= anomalyThreshold;
        List<String> contributors = identifyContributors(vector, expectedIntervalMs);
        String confidenceNote = trainingSource == TrainingSource.SYNTHETIC_DEMO_DATASET
                ? "Modèle amorcé sur jeu synthétique de démo (" + modelVersion + ")."
                : "Modèle entraîné sur " + realTrainingSamples.size() + " observations réelles (" + modelVersion + ").";

        return new AnomalyDetectionResult(
                vector.nodeId(),
                now,
                score,
                anomaly ? "ANOMALY" : "NORMAL",
                contributors,
                modelVersion,
                confidenceNote
        );
    }

    public synchronized ModelEvaluationReport evaluateOnSyntheticBenchmark() {
        if (this.model == null) {
            trainWithSyntheticDemoDataset();
        }
        List<SyntheticDemoDataset.LabelledSample> evalSet = SyntheticDemoDataset.buildSyntheticEvaluationSet();
        int tp = 0;
        int fp = 0;
        int tn = 0;
        int fn = 0;
        for (SyntheticDemoDataset.LabelledSample sample : evalSet) {
            double s = model.score(sample.features());
            boolean predictedAnomaly = s >= anomalyThreshold;
            if (predictedAnomaly && sample.anomaly()) {
                tp++;
            } else if (predictedAnomaly) {
                fp++;
            } else if (!sample.anomaly()) {
                tn++;
            } else {
                fn++;
            }
        }
        double precision = (tp + fp) > 0 ? (double) tp / (tp + fp) : 0.0;
        double recall = (tp + fn) > 0 ? (double) tp / (tp + fn) : 0.0;
        double f1 = (precision + recall) > 0.0 ? (2.0 * precision * recall) / (precision + recall) : 0.0;
        double accuracy = evalSet.isEmpty() ? 0.0 : (double) (tp + tn) / evalSet.size();
        return new ModelEvaluationReport(
                modelVersion,
                trainingSource.name(),
                evalSet.size(),
                tp, fp, tn, fn,
                precision, recall, f1, accuracy,
                SyntheticDemoDataset.DISCLAIMER
        );
    }

    public synchronized void saveModel(Path targetFile) throws IOException {
        if (model == null) {
            throw new IllegalStateException("Aucun modèle entraîné à sauvegarder.");
        }
        Path parent = targetFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        PersistedModelBundle bundle = new PersistedModelBundle(
                model, modelVersion, trainingSource, lastTrainedAtMs);
        try (ObjectOutputStream oos = new ObjectOutputStream(Files.newOutputStream(targetFile))) {
            oos.writeObject(bundle);
        }
    }

    public synchronized boolean loadModel(Path sourceFile) throws IOException, ClassNotFoundException {
        if (sourceFile == null || !Files.exists(sourceFile)) {
            return false;
        }
        try (ObjectInputStream ois = new ObjectInputStream(Files.newInputStream(sourceFile))) {
            Object obj = ois.readObject();
            if (obj instanceof PersistedModelBundle bundle) {
                this.model = bundle.model;
                this.modelVersion = bundle.version;
                this.trainingSource = bundle.source;
                this.lastTrainedAtMs = bundle.trainedAtMs;
                return true;
            }
        }
        return false;
    }

    private void saveCurrentModelQuietly() {
        if (modelsDir == null || model == null) {
            return;
        }
        try {
            saveModel(modelsDir.resolve(modelVersion + ".bin"));
            saveModel(modelsDir.resolve("latest-isolation-forest.bin"));
        } catch (Exception e) {
            ChaosLogger.warn("ML-IsolationForest", "Sauvegarde modèle impossible : " + e.getMessage());
        }
    }

    public ModelStatus getStatus() {
        return new ModelStatus(
                model != null,
                modelVersion,
                trainingSource.name(),
                realTrainingSamples.size(),
                MIN_REAL_TRAINING_SAMPLES,
                anomalyThreshold,
                lastTrainedAtMs
        );
    }

    private static List<String> identifyContributors(FeatureVector v, long expectedIntervalMs) {
        List<String> contributors = new ArrayList<>();
        if (v.networkLatencyMs() > 150.0) {
            contributors.add(String.format("Latence élevée (%.0f ms)", v.networkLatencyMs()));
        }
        double deviation = expectedIntervalMs > 0
                ? Math.abs(v.heartbeatIntervalMs() - expectedIntervalMs) / (double) expectedIntervalMs
                : 0.0;
        if (deviation > 0.35) {
            contributors.add(String.format("Intervalle heartbeat irrégulier (%d ms)", v.heartbeatIntervalMs()));
        }
        if (v.packetLossRatePercent() > 2.0 || v.missingHeartbeatCount() > 0L) {
            contributors.add(String.format("Pertes UDP (%.1f %%, %d manquants)",
                    v.packetLossRatePercent(), v.missingHeartbeatCount()));
        }
        if (v.reconnectionCount() > 0) {
            contributors.add("Reconnexions répétées (" + v.reconnectionCount() + ")");
        }
        if (v.failureHistoryCount() > 0) {
            contributors.add("Historique de pannes (" + v.failureHistoryCount() + ")");
        }
        if (contributors.isEmpty()) {
            contributors.add("Profil nominal");
        }
        return contributors;
    }

    private static boolean hasVariation(double[][] matrix) {
        if (matrix.length < 2) {
            return false;
        }
        double[] first = matrix[0];
        for (int i = 1; i < matrix.length; i++) {
            for (int j = 0; j < first.length; j++) {
                if (Double.compare(first[j], matrix[i][j]) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    public enum TrainingSource {
        NONE,
        REAL_CLUSTER_OBSERVATIONS,
        SYNTHETIC_DEMO_DATASET
    }

    public record ModelStatus(
            boolean trained,
            String modelVersion,
            String trainingSource,
            int realSamplesCollected,
            int minRealSamplesRequired,
            double anomalyThreshold,
            long lastTrainedAtMs
    ) implements Serializable {
    }

    public record ModelEvaluationReport(
            String modelVersion,
            String trainingSource,
            int totalSamples,
            int truePositives,
            int falsePositives,
            int trueNegatives,
            int falseNegatives,
            double precision,
            double recall,
            double f1Score,
            double accuracy,
            String disclaimer
    ) implements Serializable {
    }

    private static final class PersistedModelBundle implements Serializable {
        private static final long serialVersionUID = 1L;
        final IsolationForest model;
        final String version;
        final TrainingSource source;
        final long trainedAtMs;

        PersistedModelBundle(IsolationForest model, String version, TrainingSource source, long trainedAtMs) {
            this.model = model;
            this.version = version;
            this.source = source;
            this.trainedAtMs = trainedAtMs;
        }
    }
}
