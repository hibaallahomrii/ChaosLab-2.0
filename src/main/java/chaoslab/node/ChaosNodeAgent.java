package chaoslab.node;

import chaoslab.model.HeartbeatMessage;
import chaoslab.udp.UdpHeartbeatSender;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Agent exécuté dans chaque processus Java indépendant (Node-1 à Node-5).
 * Envoie périodiquement des heartbeats UDP, mesure CPU/mémoire réels si disponibles,
 * applique les perturbations réseau (perte, latence, partition) et exécute des tâches distribuées.
 */
public final class ChaosNodeAgent implements AutoCloseable {

    private final String nodeId;
    private final String coordinatorHost;
    private final int coordinatorPort;
    private final long pid;

    private final AtomicLong sequence = new AtomicLong(0L);
    private final AtomicLong heartbeatIntervalMs;
    private final AtomicBoolean networkDropped = new AtomicBoolean(false);
    private final AtomicLong simulatedDelayMs = new AtomicLong(0L);
    private final AtomicInteger simulatedPacketLossPercent = new AtomicInteger(0);
    private final AtomicReference<String> partitionGroup = new AtomicReference<>("");
    private final AtomicBoolean partitionBlocked = new AtomicBoolean(false);
    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private final CountDownLatch stopLatch = new CountDownLatch(1);

    private final ScheduledExecutorService scheduler;
    private final ScheduledExecutorService delayedUdpExecutor;
    private final ExecutorService taskExecutor;
    private final Map<String, LocalTaskState> localTasks = new ConcurrentHashMap<>();

    private UdpHeartbeatSender udpSender;
    private NodeControlChannel controlChannel;
    private ScheduledFuture<?> heartbeatTask;

    public ChaosNodeAgent(String nodeId, long initialIntervalMs, String coordinatorHost, int coordinatorPort) {
        this.nodeId = nodeId;
        this.heartbeatIntervalMs = new AtomicLong(Math.max(200L, initialIntervalMs));
        this.coordinatorHost = coordinatorHost;
        this.coordinatorPort = coordinatorPort;
        this.pid = ProcessHandle.current().pid();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "heartbeat-" + nodeId);
            t.setDaemon(true);
            return t;
        });
        this.delayedUdpExecutor = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "udp-delay-" + nodeId);
            t.setDaemon(true);
            return t;
        });
        this.taskExecutor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "task-worker-" + nodeId);
            t.setDaemon(true);
            return t;
        });
    }

    public void start() throws IOException {
        this.udpSender = new UdpHeartbeatSender(coordinatorHost, coordinatorPort);
        this.controlChannel = new NodeControlChannel(nodeId, ChaosConfig.controlPortForNode(nodeId), this);
        this.controlChannel.start();
        scheduleHeartbeatTask(heartbeatIntervalMs.get());
        ChaosLogger.info(nodeId, "Processus démarré (PID=" + pid + ", intervalle="
                + heartbeatIntervalMs.get() + " ms, cible UDP=" + coordinatorHost + ":" + coordinatorPort + ")");
    }

    private synchronized void scheduleHeartbeatTask(long intervalMs) {
        if (heartbeatTask != null) {
            heartbeatTask.cancel(false);
        }
        heartbeatTask = scheduler.scheduleAtFixedRate(
                this::sendHeartbeatTick,
                0L,
                intervalMs,
                TimeUnit.MILLISECONDS
        );
    }

    private void sendHeartbeatTick() {
        if (stopped.get()) {
            return;
        }
        long seq = sequence.incrementAndGet();
        if (networkDropped.get() || partitionBlocked.get()) {
            return;
        }
        int lossPct = simulatedPacketLossPercent.get();
        if (lossPct > 0 && ThreadLocalRandom.current().nextInt(100) < lossPct) {
            ChaosLogger.warn(nodeId, "Paquet heartbeat UDP #" + seq + " perdu (taux simulé=" + lossPct + "%)");
            return;
        }

        long now = System.currentTimeMillis();
        double cpuPct = readCpuUsagePercent();
        double memPct = readMemoryUsagePercent();
        HeartbeatMessage msg = new HeartbeatMessage(nodeId, seq, now, pid, "", cpuPct, memPct, "");

        long delayMs = simulatedDelayMs.get();
        if (delayMs > 0L) {
            delayedUdpExecutor.schedule(() -> transmitUdp(msg, seq), delayMs, TimeUnit.MILLISECONDS);
        } else {
            transmitUdp(msg, seq);
        }
    }

    private void transmitUdp(HeartbeatMessage msg, long seq) {
        if (stopped.get() || networkDropped.get() || partitionBlocked.get()) {
            return;
        }
        try {
            udpSender.send(msg);
            if (seq == 1 || seq % 10 == 0) {
                ChaosLogger.info(nodeId, "Heartbeat UDP envoyé seq=" + seq);
            }
        } catch (IOException e) {
            ChaosLogger.warn(nodeId, "Échec envoi heartbeat UDP seq=" + seq + " : " + e.getMessage());
        }
    }

    public void setNetworkDropped(boolean dropped) {
        boolean previous = networkDropped.getAndSet(dropped);
        if (previous != dropped) {
            if (dropped) {
                ChaosLogger.warn(nodeId, "PERTE RÉSEAU SIMULÉE activée : processus actif, envoi UDP suspendu");
            } else {
                ChaosLogger.info(nodeId, "RÉSEAU RESTAURÉ : reprise immédiate des heartbeats UDP");
                sendHeartbeatTick();
            }
        }
    }

    public boolean isNetworkDropped() {
        return networkDropped.get();
    }

    public void setSimulatedDelayMs(long delayMs) {
        long clamped = Math.max(0L, Math.min(delayMs, 15_000L));
        simulatedDelayMs.set(clamped);
        ChaosLogger.info(nodeId, "Délai réseau UDP configuré à " + clamped + " ms");
    }

    public long getSimulatedDelayMs() {
        return simulatedDelayMs.get();
    }

    public void setSimulatedPacketLossPercent(int percent) {
        int clamped = Math.max(0, Math.min(percent, 100));
        simulatedPacketLossPercent.set(clamped);
        ChaosLogger.info(nodeId, "Taux de perte de paquets simulé configuré à " + clamped + " %");
    }

    public int getSimulatedPacketLossPercent() {
        return simulatedPacketLossPercent.get();
    }

    public void setPartition(String group, boolean blockCoordinatorLink) {
        partitionGroup.set(group == null ? "" : group.trim());
        partitionBlocked.set(blockCoordinatorLink);
        ChaosLogger.warn(nodeId, "Partition configurée : groupe='" + partitionGroup.get()
                + "', lien coordinateur bloqué=" + blockCoordinatorLink);
    }

    public String getPartitionGroup() {
        return partitionGroup.get();
    }

    public void clearChaos() {
        simulatedDelayMs.set(0L);
        simulatedPacketLossPercent.set(0);
        partitionGroup.set("");
        partitionBlocked.set(false);
        setNetworkDropped(false);
    }

    public String submitTask(String taskId, String attemptId, String taskType, int workloadSteps) {
        int steps = Math.max(4, Math.min(workloadSteps, 20));
        LocalTaskState state = new LocalTaskState(taskId, attemptId, taskType);
        localTasks.put(taskId, state);
        taskExecutor.submit(() -> executeLocalWorkload(state, steps));
        return "ACCEPTED";
    }

    public String getTaskStatusString(String taskId) {
        LocalTaskState state = localTasks.get(taskId);
        if (state == null) {
            return "NOT_FOUND";
        }
        return "TASK|" + state.status.get() + "|" + state.progress.get() + "|" + state.result.get();
    }

    public void cancelTask(String taskId) {
        LocalTaskState state = localTasks.get(taskId);
        if (state != null) {
            state.cancelled.set(true);
            state.status.compareAndSet("RUNNING", "CANCELLED");
        }
    }

    public int getActiveTaskCount() {
        int count = 0;
        for (LocalTaskState st : localTasks.values()) {
            if ("RUNNING".equals(st.status.get())) {
                count++;
            }
        }
        return count;
    }

    private void executeLocalWorkload(LocalTaskState state, int steps) {
        try {
            long checksum = 0L;
            for (int i = 1; i <= steps; i++) {
                if (stopped.get() || state.cancelled.get()) {
                    state.status.set("CANCELLED");
                    state.result.set("Tâche interrompue sur " + nodeId);
                    return;
                }
                checksum += performStepWork(state.taskType, i, state.taskId);
                int pct = (i * 100) / steps;
                state.progress.set(pct);
                Thread.sleep(320L);
            }
            state.result.set("Calcul terminé sur " + nodeId + " (tentative=" + state.attemptId + ", checksum=" + checksum + ")");
            state.status.set("COMPLETED");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            state.status.set("CANCELLED");
            state.result.set("Interrompue sur " + nodeId);
        } catch (Exception e) {
            state.status.set("FAILED");
            state.result.set("Erreur exécution sur " + nodeId + " : " + e.getMessage());
        }
    }

    private static long performStepWork(String taskType, int step, String taskId) throws Exception {
        if ("NUMERIC_COMPUTE".equals(taskType)) {
            int limit = 2500 + (step * 150);
            int primes = 0;
            for (int n = 2; n <= limit; n++) {
                boolean prime = true;
                for (int d = 2; d * d <= n; d++) {
                    if (n % d == 0) {
                        prime = false;
                        break;
                    }
                }
                if (prime) {
                    primes++;
                }
            }
            return primes;
        }
        if ("FILE_PROCESSING".equals(taskType)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest((taskId + ":chunk-" + step).getBytes(StandardCharsets.UTF_8));
            return ((long) (hash[0] & 0xFF) << 8) | (hash[1] & 0xFF);
        }
        long sum = 0L;
        for (int i = 1; i <= 5000; i++) {
            sum += (long) i * step;
        }
        return sum % 100_000L;
    }

    public long getPid() {
        return pid;
    }

    public void updateHeartbeatInterval(long newIntervalMs) {
        long clamped = Math.max(200L, newIntervalMs);
        heartbeatIntervalMs.set(clamped);
        if (!stopped.get()) {
            scheduleHeartbeatTask(clamped);
            ChaosLogger.info(nodeId, "Intervalle heartbeat mis à jour : " + clamped + " ms");
        }
    }

    public void requestStop() {
        if (stopped.compareAndSet(false, true)) {
            ChaosLogger.info(nodeId, "Arrêt demandé sur le nœud (PID=" + pid + ")");
            stopLatch.countDown();
        }
    }

    public void awaitTermination() throws InterruptedException {
        stopLatch.await();
    }

    private static double readCpuUsagePercent() {
        try {
            OperatingSystemMXBean bean = ManagementFactory.getOperatingSystemMXBean();
            if (bean instanceof com.sun.management.OperatingSystemMXBean sunBean) {
                double load = sunBean.getProcessCpuLoad();
                if (load >= 0.0) {
                    return Math.min(100.0, Math.max(0.0, load * 100.0));
                }
            }
        } catch (Throwable ignored) {
        }
        return -1.0;
    }

    private static double readMemoryUsagePercent() {
        try {
            Runtime rt = Runtime.getRuntime();
            long max = rt.maxMemory();
            long used = rt.totalMemory() - rt.freeMemory();
            if (max > 0L && used >= 0L) {
                return Math.min(100.0, Math.max(0.0, (used * 100.0) / max));
            }
        } catch (Throwable ignored) {
        }
        return -1.0;
    }

    @Override
    public void close() {
        stopped.set(true);
        stopLatch.countDown();
        if (heartbeatTask != null) {
            heartbeatTask.cancel(true);
        }
        scheduler.shutdownNow();
        delayedUdpExecutor.shutdownNow();
        taskExecutor.shutdownNow();
        if (controlChannel != null) {
            controlChannel.close();
        }
        if (udpSender != null) {
            udpSender.close();
        }
        ChaosLogger.info(nodeId, "Ressources libérées proprement");
    }

    private static final class LocalTaskState {
        final String taskId;
        final String attemptId;
        final String taskType;
        final AtomicReference<String> status = new AtomicReference<>("RUNNING");
        final AtomicInteger progress = new AtomicInteger(0);
        final AtomicReference<String> result = new AtomicReference<>("");
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        LocalTaskState(String taskId, String attemptId, String taskType) {
            this.taskId = taskId;
            this.attemptId = attemptId;
            this.taskType = taskType;
        }
    }
}
