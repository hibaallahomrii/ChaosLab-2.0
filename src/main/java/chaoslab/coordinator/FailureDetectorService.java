package chaoslab.coordinator;

import chaoslab.model.ChaosEvent;
import chaoslab.model.FailureDetectorConfig;
import chaoslab.model.HeartbeatMessage;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.monitoring.NodeMetricSample;
import chaoslab.node.NodeControlChannel;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Détecteur de pannes distribué basé sur les délais d'attente (timeouts) des heartbeats UDP.
 * Collecte également les métriques réelles de supervision (latence, jitter, paquets manquants,
 * reconnexions, disponibilité, MTTD/MTTR, CPU/RAM si fournis par le nœud).
 *
 * <p>Note théorique importante : l'absence de heartbeat ne prouve pas formellement qu'un
 * processus est arrêté ; dans un système asynchrone, une congestion ou une perte de paquets
 * produit exactement le même symptôme (détecteur de pannes non fiable / eventually accurate).
 */
public final class FailureDetectorService implements AutoCloseable {

    private static final long CHECK_PERIOD_MS = 200L;

    private final Map<String, MutableNodeRecord> records = new ConcurrentHashMap<>();
    private final AtomicReference<FailureDetectorConfig> configRef;
    private final Consumer<ChaosEvent> eventSink;
    private final List<Consumer<String>> failureListeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService detectorExecutor;

    private volatile Consumer<NodeMetricSample> sampleSink;
    private volatile BiConsumer<ChaosEvent, Long> incidentSink;

    public FailureDetectorService(FailureDetectorConfig initialConfig, Consumer<ChaosEvent> eventSink) {
        this.configRef = new AtomicReference<>(initialConfig);
        this.eventSink = eventSink;
        for (String nodeId : ChaosConfig.NODE_IDS) {
            records.put(nodeId, new MutableNodeRecord(nodeId));
        }
        this.detectorExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "failure-detector");
            t.setDaemon(true);
            return t;
        });
    }

    public void setSampleSink(Consumer<NodeMetricSample> sampleSink) {
        this.sampleSink = sampleSink;
    }

    public void setIncidentSink(BiConsumer<ChaosEvent, Long> incidentSink) {
        this.incidentSink = incidentSink;
    }

    public void addFailureListener(Consumer<String> listener) {
        if (listener != null) {
            failureListeners.add(listener);
        }
    }

    public void start() {
        detectorExecutor.scheduleAtFixedRate(
                this::evaluateAllNodes,
                CHECK_PERIOD_MS,
                CHECK_PERIOD_MS,
                TimeUnit.MILLISECONDS
        );
        ChaosLogger.info("FailureDetector", "Détecteur de pannes démarré (" + configRef.get() + ")");
    }

    public void updateConfig(FailureDetectorConfig newConfig) {
        configRef.set(newConfig);
        ChaosLogger.info("FailureDetector", "Configuration mise à jour : " + newConfig);
    }

    public FailureDetectorConfig getConfig() {
        return configRef.get();
    }

    /**
     * Traite la réception d'un heartbeat UDP valide pour un nœud donné.
     */
    public void onHeartbeat(HeartbeatMessage msg) {
        MutableNodeRecord rec = records.get(msg.getNodeId());
        if (rec == null) {
            ChaosLogger.warn("FailureDetector", "Heartbeat ignoré pour un nœud inconnu : " + msg.getNodeId());
            return;
        }

        long now = System.currentTimeMillis();
        ChaosEvent emitted = null;
        long recoveryDurationMs = -1L;
        NodeMetricSample sample = null;

        synchronized (rec) {
            boolean restartedProcess = msg.getPid() > 0L && rec.pid > 0L && msg.getPid() != rec.pid;
            if (!restartedProcess && msg.getSequenceNumber() <= rec.lastSequenceNumber && rec.state == NodeState.ACTIVE) {
                return;
            }

            long prevHbMs = rec.lastHeartbeatMs;
            long prevSeq = rec.lastSequenceNumber;

            if (!restartedProcess && prevSeq > 0L && msg.getSequenceNumber() > prevSeq + 1L) {
                rec.missingHeartbeatCount += (msg.getSequenceNumber() - prevSeq - 1L);
            }
            if (prevHbMs > 0L) {
                rec.lastHeartbeatIntervalMs = Math.max(1L, now - prevHbMs);
            } else {
                rec.lastHeartbeatIntervalMs = configRef.get().getHeartbeatIntervalMs();
            }

            if (msg.getTimestampMillis() > 0L) {
                long rawLatency = now - msg.getTimestampMillis();
                rec.latencyMs = (rawLatency >= 0L && rawLatency <= 60_000L) ? (double) rawLatency : -1.0;
            }
            if (msg.getCpuUsagePercent() >= 0.0) {
                rec.cpuUsagePercent = msg.getCpuUsagePercent();
            }
            if (msg.getMemoryUsagePercent() >= 0.0) {
                rec.memoryUsagePercent = msg.getMemoryUsagePercent();
            }

            rec.lastHeartbeatMs = now;
            rec.lastSequenceNumber = msg.getSequenceNumber();
            rec.totalHeartbeats++;
            rec.networkPartitioned = false;
            rec.processRunning = true;
            if (msg.getPid() > 0) {
                rec.pid = msg.getPid();
            }
            if (msg.getSourceIp() != null && !msg.getSourceIp().isBlank()) {
                rec.ipAddress = msg.getSourceIp();
                NodeControlChannel.registerNodeHost(rec.nodeId, rec.ipAddress);
            }

            accountTime(rec, now);
            if (rec.state == NodeState.STOPPED) {
                if (rec.observedStartMs == 0L) {
                    rec.observedStartMs = now;
                }
                rec.activeSinceMs = now;
                rec.lastAccountingMs = now;
                rec.state = NodeState.ACTIVE;
                rec.lastDetectionDurationMs = -1L;
                emitted = new ChaosEvent(
                        now,
                        rec.nodeId,
                        NodeEventType.NODE_STARTED,
                        rec.nodeId + " est passé à ACTIVE (seq=" + msg.getSequenceNumber()
                                + (rec.pid > 0 ? ", PID=" + rec.pid : "") + ")",
                        -1L,
                        "COORDINATOR"
                );
            } else if (rec.state == NodeState.SUSPECT
                    || rec.state == NodeState.FAILED
                    || rec.state == NodeState.RECOVERING) {
                NodeState previous = rec.state;
                rec.state = NodeState.ACTIVE;
                rec.reconnectionCount++;
                rec.activeSinceMs = now;
                if (rec.failedAtMs > 0L) {
                    recoveryDurationMs = Math.max(0L, now - rec.failedAtMs);
                    rec.failedAtMs = 0L;
                }
                emitted = new ChaosEvent(
                        now,
                        rec.nodeId,
                        NodeEventType.NODE_RECOVERED,
                        rec.nodeId + " récupéré (" + previous + " -> ACTIVE, seq=" + msg.getSequenceNumber() + ")",
                        rec.lastDetectionDurationMs,
                        "COORDINATOR"
                );
            }

            sample = toSampleLocked(rec, now);
        }

        if (emitted != null) {
            emitEvent(emitted, recoveryDurationMs);
        }
        if (sample != null && sampleSink != null) {
            sampleSink.accept(sample);
        }
    }

    private void evaluateAllNodes() {
        FailureDetectorConfig cfg = configRef.get();
        long now = System.currentTimeMillis();

        for (String nodeId : ChaosConfig.NODE_IDS) {
            MutableNodeRecord rec = records.get(nodeId);
            if (rec == null) {
                continue;
            }

            ChaosEvent emitted = null;
            boolean newlyFailed = false;
            NodeMetricSample failureSample = null;

            synchronized (rec) {
                if (rec.state == NodeState.ACTIVE && rec.lastHeartbeatMs > 0L) {
                    long elapsed = now - rec.lastHeartbeatMs;
                    if (elapsed >= cfg.getFailedThresholdMs()) {
                        accountTime(rec, now);
                        rec.state = NodeState.FAILED;
                        rec.failureCount++;
                        rec.failedAtMs = now;
                        rec.activeSinceMs = 0L;
                        rec.lastDetectionDurationMs = elapsed;
                        newlyFailed = true;
                        failureSample = toSampleLocked(rec, now);
                        emitted = new ChaosEvent(
                                now,
                                rec.nodeId,
                                NodeEventType.NODE_FAILED,
                                rec.nodeId + " marqué FAILED après " + elapsed + " ms sans heartbeat",
                                elapsed,
                                "COORDINATOR"
                        );
                    } else if (elapsed >= cfg.getSuspectThresholdMs()) {
                        accountTime(rec, now);
                        rec.state = NodeState.SUSPECT;
                        emitted = new ChaosEvent(
                                now,
                                rec.nodeId,
                                NodeEventType.NODE_SUSPECT,
                                rec.nodeId + " marqué SUSPECT (" + elapsed + " ms sans heartbeat)",
                                elapsed,
                                "COORDINATOR"
                        );
                    }
                } else if (rec.state == NodeState.SUSPECT && rec.lastHeartbeatMs > 0L) {
                    long elapsed = now - rec.lastHeartbeatMs;
                    if (elapsed >= cfg.getFailedThresholdMs()) {
                        accountTime(rec, now);
                        rec.state = NodeState.FAILED;
                        rec.failureCount++;
                        rec.failedAtMs = now;
                        rec.activeSinceMs = 0L;
                        rec.lastDetectionDurationMs = elapsed;
                        newlyFailed = true;
                        failureSample = toSampleLocked(rec, now);
                        emitted = new ChaosEvent(
                                now,
                                rec.nodeId,
                                NodeEventType.NODE_FAILED,
                                rec.nodeId + " marqué FAILED après " + elapsed + " ms sans heartbeat",
                                elapsed,
                                "COORDINATOR"
                        );
                    }
                } else if (rec.state == NodeState.RECOVERING && rec.recoveringSinceMs > 0L) {
                    long recoveryWait = now - rec.recoveringSinceMs;
                    long recoveryTimeoutMs = Math.max(cfg.getFailedThresholdMs(), 5000L);
                    if (recoveryWait >= recoveryTimeoutMs) {
                        accountTime(rec, now);
                        rec.state = NodeState.FAILED;
                        if (rec.failedAtMs == 0L) {
                            rec.failureCount++;
                            rec.failedAtMs = now;
                            rec.lastDetectionDurationMs = recoveryWait;
                            newlyFailed = true;
                        }
                        rec.activeSinceMs = 0L;
                        failureSample = toSampleLocked(rec, now);
                        emitted = new ChaosEvent(
                                now,
                                rec.nodeId,
                                NodeEventType.NODE_FAILED,
                                rec.nodeId + " n'a pas répondu durant la récupération (" + recoveryWait + " ms)",
                                recoveryWait,
                                "COORDINATOR"
                        );
                    }
                }
            }

            if (emitted != null) {
                emitEvent(emitted, -1L);
            }
            if (failureSample != null && sampleSink != null) {
                sampleSink.accept(failureSample);
            }
            if (newlyFailed) {
                for (Consumer<String> listener : failureListeners) {
                    try {
                        listener.accept(nodeId);
                    } catch (Exception e) {
                        ChaosLogger.warn("FailureDetector", "Erreur listener panne pour " + nodeId + " : " + e.getMessage());
                    }
                }
            }
        }
    }

    public void markNodeRecovering(String nodeId) {
        MutableNodeRecord rec = records.get(nodeId);
        if (rec == null) {
            return;
        }
        long now = System.currentTimeMillis();
        ChaosEvent emitted = null;
        synchronized (rec) {
            if (rec.state != NodeState.ACTIVE) {
                rec.state = NodeState.RECOVERING;
                rec.recoveringSinceMs = now;
                rec.networkPartitioned = false;
                emitted = new ChaosEvent(
                        now,
                        nodeId,
                        NodeEventType.NODE_RECOVERING,
                        nodeId + " en cours de récupération (RECOVERING)",
                        -1L,
                        "COORDINATOR"
                );
            }
        }
        if (emitted != null) {
            emitEvent(emitted, -1L);
        }
    }

    public void markProcessStoppedFlag(String nodeId, long pid) {
        MutableNodeRecord rec = records.get(nodeId);
        if (rec == null) {
            return;
        }
        synchronized (rec) {
            rec.processRunning = false;
            rec.networkPartitioned = false;
            if (pid > 0) {
                rec.pid = pid;
            }
        }
    }

    public void markNetworkPartitionedFlag(String nodeId, boolean partitioned) {
        MutableNodeRecord rec = records.get(nodeId);
        if (rec == null) {
            return;
        }
        synchronized (rec) {
            rec.networkPartitioned = partitioned;
        }
    }

    public void updateChaosMetadata(String nodeId, String partitionGroup, long delayMs, int packetLossPct) {
        MutableNodeRecord rec = records.get(nodeId);
        if (rec == null) {
            return;
        }
        synchronized (rec) {
            rec.partitionGroup = partitionGroup == null ? "" : partitionGroup;
            rec.simulatedDelayMs = Math.max(0L, delayMs);
            rec.simulatedPacketLossPercent = Math.max(0, Math.min(100, packetLossPct));
        }
    }

    public void syncRuntimeMetadata(String nodeId, boolean processRunning, long pid, boolean networkPartitioned) {
        MutableNodeRecord rec = records.get(nodeId);
        if (rec == null) {
            return;
        }
        synchronized (rec) {
            rec.processRunning = processRunning;
            rec.pid = processRunning ? pid : -1L;
            if (processRunning) {
                rec.networkPartitioned = networkPartitioned;
            } else {
                rec.networkPartitioned = false;
            }
        }
    }

    public void resetAllToStopped() {
        long now = System.currentTimeMillis();
        for (String nodeId : ChaosConfig.NODE_IDS) {
            MutableNodeRecord rec = records.get(nodeId);
            if (rec == null) {
                continue;
            }
            boolean wasNotStopped;
            synchronized (rec) {
                wasNotStopped = rec.state != NodeState.STOPPED;
                rec.state = NodeState.STOPPED;
                rec.lastHeartbeatMs = 0L;
                rec.lastSequenceNumber = 0L;
                rec.lastDetectionDurationMs = -1L;
                rec.recoveringSinceMs = 0L;
                rec.failedAtMs = 0L;
                rec.activeSinceMs = 0L;
                rec.networkPartitioned = false;
                rec.processRunning = false;
                rec.pid = -1L;
                rec.observedStartMs = 0L;
                rec.lastAccountingMs = 0L;
                rec.activeAccumulatedMs = 0L;
                rec.latencyMs = -1.0;
                rec.partitionGroup = "";
                rec.simulatedDelayMs = 0L;
                rec.simulatedPacketLossPercent = 0;
            }
            if (wasNotStopped) {
                emitEvent(new ChaosEvent(
                        now,
                        nodeId,
                        NodeEventType.NODE_STOPPED,
                        nodeId + " arrêté (STOPPED)",
                        -1L,
                        "COORDINATOR"
                ), -1L);
            }
        }
    }

    public NodeInfo getNodeStatus(String nodeId) {
        MutableNodeRecord rec = records.get(nodeId);
        if (rec == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        synchronized (rec) {
            return toNodeInfoLocked(rec, now);
        }
    }

    public List<NodeInfo> getNodeStatuses() {
        long now = System.currentTimeMillis();
        List<NodeInfo> result = new ArrayList<>(ChaosConfig.NODE_IDS.size());
        for (String nodeId : ChaosConfig.NODE_IDS) {
            MutableNodeRecord rec = records.get(nodeId);
            if (rec != null) {
                synchronized (rec) {
                    result.add(toNodeInfoLocked(rec, now));
                }
            }
        }
        return result;
    }

    private static NodeInfo toNodeInfoLocked(MutableNodeRecord rec, long now) {
        accountTime(rec, now);
        double availability = -1.0;
        if (rec.observedStartMs > 0L && now > rec.observedStartMs) {
            long observed = now - rec.observedStartMs;
            availability = Math.min(100.0, Math.max(0.0, (rec.activeAccumulatedMs * 100.0) / observed));
        }
        double lossRate = computeLossRateLocked(rec);
        long uptime = (rec.state == NodeState.ACTIVE && rec.activeSinceMs > 0L)
                ? Math.max(0L, now - rec.activeSinceMs)
                : 0L;
        return new NodeInfo(
                rec.nodeId,
                rec.state,
                rec.lastHeartbeatMs,
                rec.lastSequenceNumber,
                rec.lastDetectionDurationMs,
                rec.networkPartitioned,
                rec.processRunning,
                rec.pid,
                rec.totalHeartbeats,
                rec.ipAddress,
                rec.failureCount,
                availability,
                rec.latencyMs,
                rec.missingHeartbeatCount,
                lossRate,
                rec.reconnectionCount,
                rec.cpuUsagePercent,
                rec.memoryUsagePercent,
                uptime,
                rec.partitionGroup,
                rec.simulatedDelayMs,
                rec.simulatedPacketLossPercent,
                -1.0,
                "LOW",
                0
        );
    }

    private static NodeMetricSample toSampleLocked(MutableNodeRecord rec, long now) {
        long uptime = (rec.state == NodeState.ACTIVE && rec.activeSinceMs > 0L)
                ? Math.max(0L, now - rec.activeSinceMs)
                : 0L;
        return new NodeMetricSample(
                rec.nodeId,
                now,
                rec.lastHeartbeatIntervalMs,
                rec.latencyMs,
                rec.missingHeartbeatCount,
                rec.reconnectionCount,
                computeLossRateLocked(rec),
                rec.cpuUsagePercent,
                rec.memoryUsagePercent,
                uptime,
                rec.state.name(),
                rec.failureCount,
                -1.0,
                "LOW"
        );
    }

    private static double computeLossRateLocked(MutableNodeRecord rec) {
        long totalExpected = rec.totalHeartbeats + rec.missingHeartbeatCount;
        if (totalExpected <= 0L) {
            return 0.0;
        }
        return Math.min(100.0, Math.max(0.0, (rec.missingHeartbeatCount * 100.0) / totalExpected));
    }

    private static void accountTime(MutableNodeRecord rec, long now) {
        if (rec.observedStartMs <= 0L) {
            return;
        }
        if (rec.lastAccountingMs > 0L && now > rec.lastAccountingMs && rec.state == NodeState.ACTIVE) {
            rec.activeAccumulatedMs += (now - rec.lastAccountingMs);
        }
        rec.lastAccountingMs = now;
    }

    private void emitEvent(ChaosEvent event, long recoveryDurationMs) {
        ChaosLogger.info("FailureDetector", event.getMessage());
        if (incidentSink != null) {
            incidentSink.accept(event, recoveryDurationMs);
        }
        if (eventSink != null) {
            eventSink.accept(event);
        }
    }

    @Override
    public void close() {
        detectorExecutor.shutdownNow();
    }

    private static final class MutableNodeRecord {
        final String nodeId;
        NodeState state = NodeState.STOPPED;
        long lastHeartbeatMs = 0L;
        long lastSequenceNumber = 0L;
        long lastDetectionDurationMs = -1L;
        long recoveringSinceMs = 0L;
        long failedAtMs = 0L;
        long activeSinceMs = 0L;
        boolean networkPartitioned = false;
        boolean processRunning = false;
        long pid = -1L;
        long totalHeartbeats = 0L;
        String ipAddress = "—";
        int failureCount = 0;
        long observedStartMs = 0L;
        long lastAccountingMs = 0L;
        long activeAccumulatedMs = 0L;

        long lastHeartbeatIntervalMs = 1000L;
        double latencyMs = -1.0;
        long missingHeartbeatCount = 0L;
        int reconnectionCount = 0;
        double cpuUsagePercent = -1.0;
        double memoryUsagePercent = -1.0;
        String partitionGroup = "";
        long simulatedDelayMs = 0L;
        int simulatedPacketLossPercent = 0;

        MutableNodeRecord(String nodeId) {
            this.nodeId = nodeId;
        }
    }
}
