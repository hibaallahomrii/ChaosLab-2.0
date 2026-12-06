package chaoslab.ml;

import java.util.ArrayList;
import java.util.List;

/**
 * Petit jeu de données synthétique de démonstration et d'évaluation hors-ligne pour Isolation Forest.
 *
 * <p>AVERTISSEMENT IMPORTANT : ces données sont exclusivement synthétiques et destinées à amorcer
 * la démonstration ou tester le détecteur. Elles ne constituent en aucun cas une preuve des
 * performances du système sur un trafic de production réel.
 */
public final class SyntheticDemoDataset {

    public static final String DISCLAIMER =
            "Jeu de données synthétique de démonstration (ne représente pas une preuve de performance en production).";

    private SyntheticDemoDataset() {
    }

    /**
     * Génère 40 observations synthétiques représentant un comportement nominal sain :
     * faible jitter (0.01..0.09), faible latence (2..28 ms), 0 perte, 0 reconnexion, 0 panne.
     */
    public static double[][] buildSyntheticNormalTrainingSet() {
        double[][] data = new double[40][6];
        for (int i = 0; i < data.length; i++) {
            double jitter = 0.01 + ((i % 9) * 0.01);
            double latency = 2.0 + ((i * 7) % 26);
            data[i] = new double[]{jitter, latency, 0.0, 0.0, 0.0, 0.0};
        }
        return data;
    }

    /**
     * Jeu d'évaluation labellisé synthétique (10 cas normaux, 10 anomalies marquées).
     */
    public static List<LabelledSample> buildSyntheticEvaluationSet() {
        List<LabelledSample> samples = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            samples.add(new LabelledSample(
                    new double[]{0.02 + (i * 0.006), 4.0 + (i * 2.0), 0.0, 0.0, 0.0, 0.0},
                    false,
                    "Nominal synthétique #" + (i + 1)
            ));
        }
        // Anomalies simulées : latence élevée, jitter fort, pertes de paquets, reconnexions
        samples.add(new LabelledSample(new double[]{0.95, 420.0, 3.0, 1.0, 18.0, 1.0}, true, "Latence critique + pertes"));
        samples.add(new LabelledSample(new double[]{1.40, 850.0, 6.0, 2.0, 35.0, 2.0}, true, "Dégradation sévère"));
        samples.add(new LabelledSample(new double[]{0.80, 310.0, 4.0, 1.0, 22.0, 1.0}, true, "Perte de paquets élevée"));
        samples.add(new LabelledSample(new double[]{1.85, 1200.0, 10.0, 3.0, 50.0, 3.0}, true, "Saturation & reconnexions"));
        samples.add(new LabelledSample(new double[]{0.65, 260.0, 2.0, 2.0, 12.0, 2.0}, true, "Instabilité réseau"));
        samples.add(new LabelledSample(new double[]{1.10, 620.0, 5.0, 1.0, 28.0, 1.0}, true, "Pic de latence UDP"));
        samples.add(new LabelledSample(new double[]{2.10, 1500.0, 8.0, 4.0, 42.0, 3.0}, true, "Pannes répétées"));
        samples.add(new LabelledSample(new double[]{0.75, 500.0, 3.0, 0.0, 15.0, 1.0}, true, "Délai réseau injecté"));
        samples.add(new LabelledSample(new double[]{1.30, 720.0, 7.0, 2.0, 30.0, 2.0}, true, "Perte intermittente"));
        samples.add(new LabelledSample(new double[]{0.90, 390.0, 4.0, 3.0, 25.0, 2.0}, true, "Oscillations SUSPECT/ACTIVE"));
        return samples;
    }

    public record LabelledSample(double[] features, boolean anomaly, String label) {
    }
}
