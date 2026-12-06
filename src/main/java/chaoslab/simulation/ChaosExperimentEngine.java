package chaoslab.simulation;

import chaoslab.model.ChaosEvent;
import chaoslab.model.NodeEventType;
import chaoslab.persistence.SqlitePersistenceManager;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Moteur d'expériences Chaos avancées : latence, perte de paquets, partition réseau,
 * pannes intermittentes/répétées, planification et bouton d'arrêt d'urgence.
 */
public final class ChaosExperimentEngine implements AutoCloseable {

    private final SimulationManager simulationManager;
    private final SqlitePersistenceManager persistence;
    private final Consumer<ChaosEvent> eventSink;

    private final ScheduledExecutorService scheduler;
    private final Map<String, MutableRun> runs = new ConcurrentHashMap<>();
    private final Map<String, Future<?>> activeFutures = new ConcurrentHashMap<>();
    private final AtomicLong seq = new AtomicLong(0L);
    private final AtomicBoolean emergencyStopped = new AtomicBoolean(false);

    public ChaosExperimentEngine(
            SimulationManager simulationManager,
            SqlitePersistenceManager persistence,
            Consumer<ChaosEvent> eventSink) {
        this.simulationManager = simulationManager;
        this.persistence = persistence;
        this.eventSink = eventSink;
        this.scheduler = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "chaos-experiment-engine");
            t.setDaemon(true);
            return t;
        });
        reloadHistory();
    }

    private void reloadHistory() {
        if (persistence == null || !persistence.isAvailable()) {
            return;
        }
        for (SqlitePersistenceManager.PersistedChaosExperiment rec : persistence.loadRecentChaosExperiments(50)) {
            try {
                ChaosExperimentType type = ChaosExperimentType.valueOf(rec.experimentType());
                String status = "RUNNING".equals(rec.status()) ? "STOPPED" : rec.status();
                runs.put(rec.experimentId(), new MutableRun(
                        rec.experimentId(), type, rec.targetNodeId(), status,
                        rec.startedAtMs(), rec.endedAtMs(), rec.durationMs(), rec.summary()
                ));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public ChaosExperimentRun startExperiment(ChaosExperimentConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Configuration d'expérience manquante.");
        }
        if (!ChaosConfig.isValidNodeId(config.targetNodeId())) {
            throw new IllegalArgumentException("Identifiant de nœud cible invalide : " + config.targetNodeId());
        }

        emergencyStopped.set(false);
        long now = System.currentTimeMillis();
        String expId = "EXP-" + (100L + seq.incrementAndGet());
        MutableRun run = new MutableRun(
                expId,
                config.type(),
                config.targetNodeId(),
                config.startDelayMs() > 0 ? "SCHEDULED" : "RUNNING",
                now,
                0L,
                config.durationMs(),
                config.type().getDescription() + " planifié sur " + config.targetNodeId()
        );
        runs.put(expId, run);
        persist(run);

        Future<?> future = scheduler.schedule(() -> executeRun(run, config), config.startDelayMs(), TimeUnit.MILLISECONDS);
        activeFutures.put(expId, future);
        return run.snapshot();
    }

    private void executeRun(MutableRun run, ChaosExperimentConfig config) {
        String nodeId = config.targetNodeId();
        try {
            if (emergencyStopped.get() || Thread.currentThread().isInterrupted()) {
                finishRun(run, "CANCELLED", "Interrompue avant démarrage");
                return;
            }

            run.status = "RUNNING";
            run.startedAtMs = System.currentTimeMillis();
            run.summary = "Exécution en cours : " + config.type().name() + " sur " + nodeId;
            persist(run);

            emit(new ChaosEvent(
                    run.startedAtMs,
                    nodeId,
                    NodeEventType.CHAOS_EXPERIMENT_STARTED,
                    "Expérience " + run.experimentId + " (" + config.type().name() + ") démarrée sur " + nodeId,
                    -1L,
                    "CHAOS_ENGINE"
            ));

            switch (config.type()) {
                case PROCESS_CRASH -> {
                    simulationManager.executeScenario(SimulationScenario.NODE_PROCESS_CRASH, nodeId);
                    sleepInterruptibly(config.durationMs());
                    if (config.autoRestore() && !emergencyStopped.get()) {
                        simulationManager.restoreNode(nodeId);
                    }
                }
                case NETWORK_FAILURE -> {
                    simulationManager.executeScenario(SimulationScenario.SIMULATED_NETWORK_LOSS, nodeId);
                    sleepInterruptibly(config.durationMs());
                    if (config.autoRestore() && !emergencyStopped.get()) {
                        simulationManager.restoreNode(nodeId);
                    }
                }
                case NETWORK_PARTITION -> {
                    simulationManager.applyNetworkPartition(nodeId, config.partitionGroup(), true);
                    sleepInterruptibly(config.durationMs());
                    if (config.autoRestore() && !emergencyStopped.get()) {
                        simulationManager.clearChaosOnNode(nodeId);
                        simulationManager.restoreNode(nodeId);
                    }
                }
                case NETWORK_DELAY -> {
                    long delay = config.injectedDelayMs() > 0 ? config.injectedDelayMs() : 750L;
                    simulationManager.applyNetworkDelay(nodeId, delay);
                    sleepInterruptibly(config.durationMs());
                    if (config.autoRestore() && !emergencyStopped.get()) {
                        simulationManager.clearChaosOnNode(nodeId);
                    }
                }
                case PACKET_LOSS -> {
                    int pct = config.packetLossPercent() > 0 ? config.packetLossPercent() : 45;
                    simulationManager.applyPacketLoss(nodeId, pct);
                    sleepInterruptibly(config.durationMs());
                    if (config.autoRestore() && !emergencyStopped.get()) {
                        simulationManager.clearChaosOnNode(nodeId);
                    }
                }
                case INTERMITTENT_FAILURE, REPEATED_FAILURE -> {
                    int cycles = Math.max(2, config.repetitions());
                    long phaseMs = Math.max(800L, config.durationMs() / (cycles * 2L));
                    for (int i = 0; i < cycles; i++) {
                        if (emergencyStopped.get() || Thread.currentThread().isInterrupted()) {
                            break;
                        }
                        if (config.type() == ChaosExperimentType.INTERMITTENT_FAILURE) {
                            simulationManager.executeScenario(SimulationScenario.SIMULATED_NETWORK_LOSS, nodeId);
                        } else {
                            simulationManager.executeScenario(SimulationScenario.NODE_PROCESS_CRASH, nodeId);
                        }
                        sleepInterruptibly(phaseMs);
                        if (emergencyStopped.get() || Thread.currentThread().isInterrupted()) {
                            break;
                        }
                        simulationManager.restoreNode(nodeId);
                        sleepInterruptibly(phaseMs);
                    }
                }
                case RECOVERY_SCENARIO -> {
                    simulationManager.executeScenario(SimulationScenario.NODE_PROCESS_CRASH, nodeId);
                    sleepInterruptibly(config.durationMs());
                    if (!emergencyStopped.get()) {
                        simulationManager.restoreNode(nodeId);
                    }
                }
            }

            if (emergencyStopped.get()) {
                finishRun(run, "EMERGENCY_STOPPED", "Expérience interrompue par arrêt d'urgence.");
            } else {
                finishRun(run, "COMPLETED",
                        "Expérience " + config.type().name() + " terminée sur " + nodeId
                                + (config.autoRestore() ? " (nœud restauré)" : ""));
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            finishRun(run, "STOPPED", "Expérience interrompue.");
        } catch (Exception e) {
            finishRun(run, "FAILED", "Erreur expérience : " + e.getMessage());
            ChaosLogger.warn("ChaosEngine", "Expérience " + run.experimentId + " en erreur : " + e.getMessage());
        } finally {
            activeFutures.remove(run.experimentId);
        }
    }

    public synchronized int emergencyStopAll() {
        emergencyStopped.set(true);
        int stopped = 0;
        for (Map.Entry<String, Future<?>> entry : activeFutures.entrySet()) {
            entry.getValue().cancel(true);
            stopped++;
        }
        activeFutures.clear();

        for (MutableRun run : runs.values()) {
            if ("RUNNING".equals(run.status) || "SCHEDULED".equals(run.status)) {
                finishRun(run, "EMERGENCY_STOPPED", "Arrêt d'urgence déclenché");
            }
        }

        // Nettoie le chaos sur les nœuds joignables
        for (String nodeId : ChaosConfig.NODE_IDS) {
            try {
                simulationManager.clearChaosOnNode(nodeId);
            } catch (Exception ignored) {
            }
        }

        emit(new ChaosEvent(
                System.currentTimeMillis(),
                "CLUSTER",
                NodeEventType.CHAOS_EXPERIMENT_STOPPED,
                "ARRÊT D'URGENCE Chaos déclenché (" + stopped + " expérience(s) stoppée(s))",
                -1L,
                "CHAOS_ENGINE"
        ));
        return stopped;
    }

    public List<ChaosExperimentRun> getHistory() {
        List<ChaosExperimentRun> list = new ArrayList<>(runs.size());
        for (MutableRun r : runs.values()) {
            list.add(r.snapshot());
        }
        list.sort(Comparator.comparingLong(ChaosExperimentRun::startedAtMs).reversed());
        return list;
    }

    private void finishRun(MutableRun run, String status, String summary) {
        run.status = status;
        run.endedAtMs = System.currentTimeMillis();
        run.summary = summary;
        persist(run);
        emit(new ChaosEvent(
                run.endedAtMs,
                run.targetNodeId,
                NodeEventType.CHAOS_EXPERIMENT_STOPPED,
                "Expérience " + run.experimentId + " (" + status + ") : " + summary,
                -1L,
                "CHAOS_ENGINE"
        ));
    }

    private void persist(MutableRun run) {
        if (persistence != null && persistence.isAvailable()) {
            persistence.upsertChaosExperiment(
                    run.experimentId,
                    run.type.name(),
                    run.targetNodeId,
                    run.status,
                    run.startedAtMs,
                    run.endedAtMs,
                    run.durationMs,
                    run.summary
            );
        }
    }

    private void emit(ChaosEvent event) {
        if (eventSink != null) {
            eventSink.accept(event);
        }
    }

    private static void sleepInterruptibly(long ms) throws InterruptedException {
        if (ms > 0L) {
            Thread.sleep(ms);
        }
    }

    @Override
    public void close() {
        emergencyStopped.set(true);
        scheduler.shutdownNow();
    }

    private static final class MutableRun {
        final String experimentId;
        final ChaosExperimentType type;
        final String targetNodeId;
        volatile String status;
        volatile long startedAtMs;
        volatile long endedAtMs;
        final long durationMs;
        volatile String summary;

        MutableRun(
                String experimentId,
                ChaosExperimentType type,
                String targetNodeId,
                String status,
                long startedAtMs,
                long endedAtMs,
                long durationMs,
                String summary) {
            this.experimentId = experimentId;
            this.type = type;
            this.targetNodeId = targetNodeId;
            this.status = status;
            this.startedAtMs = startedAtMs;
            this.endedAtMs = endedAtMs;
            this.durationMs = durationMs;
            this.summary = summary;
        }

        ChaosExperimentRun snapshot() {
            return new ChaosExperimentRun(
                    experimentId, type, targetNodeId, status, startedAtMs, endedAtMs, durationMs, summary
            );
        }
    }
}
