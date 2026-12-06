package chaoslab.task;

import chaoslab.coordinator.FailureDetectorService;
import chaoslab.coordinator.NodeProcessManager;
import chaoslab.model.ChaosEvent;
import chaoslab.model.NodeEventType;
import chaoslab.model.NodeInfo;
import chaoslab.model.NodeState;
import chaoslab.persistence.SqlitePersistenceManager;
import chaoslab.util.ChaosConfig;
import chaoslab.util.ChaosLogger;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Service SOA de gestion et de tolérance aux pannes des tâches distribuées.
 *
 * <p>Garantie d'exécution documentée : {@code at-least-once} avec déduplication par clé métier
 * et identifiant de tentative distinct ({@code attemptId}), prévention des réexécutions après
 * complétion et réaffectation automatique vers un nœud {@code ACTIVE} lorsque le nœud porteur passe à {@code FAILED}.
 */
public final class TaskManagementService implements AutoCloseable {

    public static final int DEFAULT_MAX_RETRIES = 3;
    public static final String GUARANTEE_DESCRIPTION =
            "Exécution at-least-once avec déduplication par tâche/clé métier, attemptId unique par tentative et maxRetries="
                    + DEFAULT_MAX_RETRIES + " (sans protocole transactionnel 2PC).";

    private final FailureDetectorService failureDetector;
    private final NodeProcessManager processManager;
    private final SqlitePersistenceManager persistence;
    private final Consumer<ChaosEvent> eventSink;

    private final Map<String, MutableTask> tasks = new ConcurrentHashMap<>();
    private final Map<String, String> completedByDedupKey = new ConcurrentHashMap<>();
    private final Set<String> activeDispatchLock = ConcurrentHashMap.newKeySet();
    private final AtomicLong taskSequence = new AtomicLong(0L);
    private final AtomicInteger totalReassignedCount = new AtomicInteger(0);
    private final ScheduledExecutorService poller;

    public TaskManagementService(
            FailureDetectorService failureDetector,
            NodeProcessManager processManager,
            SqlitePersistenceManager persistence,
            Consumer<ChaosEvent> eventSink) {
        this.failureDetector = failureDetector;
        this.processManager = processManager;
        this.persistence = persistence;
        this.eventSink = eventSink;
        this.poller = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "task-poller");
            t.setDaemon(true);
            return t;
        });
        reloadFromPersistence();
    }

    private void reloadFromPersistence() {
        if (persistence == null || !persistence.isAvailable()) {
            return;
        }
        List<SqlitePersistenceManager.PersistedTaskRecord> loaded = persistence.loadRecentTasks(100);
        for (SqlitePersistenceManager.PersistedTaskRecord rec : loaded) {
            TaskStatus status = parseStatusSafe(rec.status());
            if (status == TaskStatus.RUNNING || status == TaskStatus.PENDING || status == TaskStatus.REASSIGNED) {
                status = TaskStatus.FAILED;
            }
            MutableTask mt = new MutableTask(
                    rec.taskId(),
                    rec.attemptId(),
                    rec.name(),
                    parseTaskTypeSafe(rec.taskType()),
                    rec.assignedNodeId(),
                    status,
                    rec.progressPercent(),
                    rec.createdAtMs(),
                    rec.startedAtMs(),
                    rec.completedAtMs(),
                    rec.retryCount(),
                    rec.maxRetries(),
                    rec.resultSummary(),
                    rec.taskId()
            );
            if (!rec.historyText().isBlank()) {
                mt.history.add(new TaskAttempt(rec.attemptId(), rec.assignedNodeId(), status,
                        rec.startedAtMs(), rec.completedAtMs(), rec.historyText()));
            }
            tasks.put(rec.taskId(), mt);
            if (status == TaskStatus.COMPLETED) {
                completedByDedupKey.put(rec.taskId(), rec.taskId());
            }
        }
    }

    public void start() {
        poller.scheduleAtFixedRate(this::pollRunningTasks, 300L, 300L, TimeUnit.MILLISECONDS);
        ChaosLogger.info("TaskService", "Service de gestion et réaffectation de tâches démarré");
    }

    public DistributedTask submitTask(
            String name,
            TaskType taskType,
            String preferredNodeId,
            int workloadSteps,
            String deduplicationKey) {
        String effectiveDedup = (deduplicationKey == null || deduplicationKey.isBlank()) ? null : deduplicationKey.trim();
        if (effectiveDedup != null) {
            String existingTaskId = completedByDedupKey.get(effectiveDedup);
            if (existingTaskId != null && tasks.containsKey(existingTaskId)) {
                MutableTask existing = tasks.get(existingTaskId);
                synchronized (existing) {
                    return existing.snapshot();
                }
            }
            if (!activeDispatchLock.add(effectiveDedup)) {
                for (MutableTask mt : tasks.values()) {
                    synchronized (mt) {
                        if (effectiveDedup.equals(mt.deduplicationKey) && !mt.isTerminal()) {
                            return mt.snapshot();
                        }
                    }
                }
            }
        }

        String targetNode = selectTargetNode(preferredNodeId, null);
        if (targetNode == null) {
            if (effectiveDedup != null) {
                activeDispatchLock.remove(effectiveDedup);
            }
            throw new IllegalStateException("Aucun nœud ACTIVE disponible pour exécuter la tâche.");
        }

        long now = System.currentTimeMillis();
        String taskId = "TASK-" + (1000L + taskSequence.incrementAndGet());
        String attemptId = taskId + "-ATT-1";
        String safeName = (name == null || name.isBlank()) ? "Tâche distribuée " + taskId : name.trim();
        TaskType safeType = taskType == null ? TaskType.NUMERIC_COMPUTE : taskType;
        int steps = Math.max(4, Math.min(workloadSteps <= 0 ? 12 : workloadSteps, 20));

        MutableTask task = new MutableTask(
                taskId, attemptId, safeName, safeType, targetNode,
                TaskStatus.PENDING, 0, now, 0L, 0L, 0, DEFAULT_MAX_RETRIES,
                "En file vers " + targetNode,
                effectiveDedup == null ? taskId : effectiveDedup
        );
        task.workloadSteps = steps;
        tasks.put(taskId, task);

        emitEvent(new ChaosEvent(now, targetNode, NodeEventType.TASK_CREATED,
                "Tâche " + taskId + " (" + safeType + ") créée -> cible " + targetNode, -1L, "TASK_SERVICE"));

        dispatchAttempt(task, targetNode, attemptId, now);
        synchronized (task) {
            return task.snapshot();
        }
    }

    public List<DistributedTask> submitDemoBatch() {
        List<DistributedTask> created = new ArrayList<>();
        TaskType[] types = TaskType.values();
        int idx = 0;
        for (String nodeId : ChaosConfig.NODE_IDS) {
            NodeInfo info = failureDetector.getNodeStatus(nodeId);
            if (info != null && info.getState() == NodeState.ACTIVE) {
                TaskType t = types[idx % types.length];
                created.add(submitTask("Lot Démo #" + (idx + 1) + " (" + t.name() + ")", t, nodeId, 14, null));
                idx++;
            }
        }
        if (created.isEmpty()) {
            throw new IllegalStateException("Démarrez d'abord le cluster afin d'avoir au moins un nœud ACTIVE.");
        }
        return created;
    }

    /**
     * Appelé automatiquement par {@link FailureDetectorService} lorsqu'un nœud passe à FAILED.
     */
    public int onNodeFailed(String failedNodeId) {
        int reassigned = 0;
        long now = System.currentTimeMillis();

        for (MutableTask task : tasks.values()) {
            String newAttemptId = null;
            String replacementNode = null;

            synchronized (task) {
                if (task.isTerminal()) {
                    continue;
                }
                if (!failedNodeId.equals(task.assignedNodeId)) {
                    continue;
                }

                // Clôture la tentative échouée dans l'historique
                task.history.add(new TaskAttempt(
                        task.attemptId,
                        failedNodeId,
                        TaskStatus.FAILED,
                        task.startedAtMs > 0 ? task.startedAtMs : task.createdAtMs,
                        now,
                        "Nœud " + failedNodeId + " passé à FAILED"
                ));

                if (task.retryCount >= task.maxRetries) {
                    task.status = TaskStatus.FAILED;
                    task.completedAtMs = now;
                    task.resultSummary = "Échec définitif : nombre maximal de tentatives atteint (" + task.maxRetries + ")";
                    persistTaskLocked(task);
                    emitEvent(new ChaosEvent(now, failedNodeId, NodeEventType.TASK_FAILED,
                            "Tâche " + task.taskId + " en échec définitif après " + task.maxRetries + " tentatives",
                            -1L, "TASK_SERVICE"));
                    continue;
                }

                replacementNode = selectTargetNode(null, failedNodeId);
                if (replacementNode == null) {
                    task.status = TaskStatus.FAILED;
                    task.completedAtMs = now;
                    task.resultSummary = "Échec : aucun autre nœud ACTIVE disponible pour réaffecter depuis " + failedNodeId;
                    persistTaskLocked(task);
                    emitEvent(new ChaosEvent(now, failedNodeId, NodeEventType.TASK_FAILED,
                            "Tâche " + task.taskId + " non réaffectable (aucun nœud ACTIVE)", -1L, "TASK_SERVICE"));
                    continue;
                }

                task.retryCount++;
                newAttemptId = task.taskId + "-ATT-" + (task.retryCount + 1);
                task.attemptId = newAttemptId;
                task.assignedNodeId = replacementNode;
                task.status = TaskStatus.REASSIGNED;
                task.progressPercent = 0;
                task.resultSummary = "Réaffectée de " + failedNodeId + " vers " + replacementNode
                        + " (tentative #" + (task.retryCount + 1) + ")";
                persistTaskLocked(task);
            }

            if (replacementNode != null && newAttemptId != null) {
                totalReassignedCount.incrementAndGet();
                reassigned++;
                emitEvent(new ChaosEvent(now, replacementNode, NodeEventType.TASK_REASSIGNED,
                        "Tâche " + task.taskId + " réaffectée automatiquement : " + failedNodeId
                                + " -> " + replacementNode + " (" + newAttemptId + ")",
                        -1L, "TASK_SERVICE"));
                dispatchAttempt(task, replacementNode, newAttemptId, now);
            }
        }
        return reassigned;
    }

    private void dispatchAttempt(MutableTask task, String targetNode, String attemptId, long now) {
        boolean accepted = processManager.submitTaskToNode(
                targetNode, task.taskId, attemptId, task.taskType.name(), task.workloadSteps);
        synchronized (task) {
            if (task.isTerminal() || !attemptId.equals(task.attemptId)) {
                return;
            }
            if (accepted) {
                task.status = TaskStatus.RUNNING;
                task.startedAtMs = now;
                task.resultSummary = "En cours sur " + targetNode + " (" + attemptId + ")";
                persistTaskLocked(task);
                emitEvent(new ChaosEvent(now, targetNode, NodeEventType.TASK_ASSIGNED,
                        "Tâche " + task.taskId + " démarrée sur " + targetNode + " (" + attemptId + ")",
                        -1L, "TASK_SERVICE"));
            } else {
                task.status = TaskStatus.FAILED;
                task.completedAtMs = now;
                task.resultSummary = "Le nœud " + targetNode + " n'a pas accepté la tâche (canal TCP injoignable)";
                persistTaskLocked(task);
                activeDispatchLock.remove(task.deduplicationKey);
            }
        }
    }

    private void pollRunningTasks() {
        long now = System.currentTimeMillis();
        for (MutableTask task : tasks.values()) {
            String nodeId;
            String taskId;
            String attemptId;
            synchronized (task) {
                if (task.status != TaskStatus.RUNNING && task.status != TaskStatus.REASSIGNED) {
                    continue;
                }
                nodeId = task.assignedNodeId;
                taskId = task.taskId;
                attemptId = task.attemptId;
            }

            Optional<String> replyOpt = processManager.queryTaskStatusOnNode(nodeId, taskId);
            if (replyOpt.isEmpty()) {
                continue;
            }
            String reply = replyOpt.get().trim();
            if (!reply.startsWith("TASK|")) {
                continue;
            }
            String[] parts = reply.split("\\|", 4);
            if (parts.length < 4) {
                continue;
            }
            String remoteStatus = parts[1];
            int progress = parseIntSafe(parts[2], 0);
            String summary = parts[3];

            ChaosEvent completionEvent = null;
            synchronized (task) {
                // Déduplication : ignore tout message tardif d'une ancienne tentative ou tâche déjà terminée
                if (task.isTerminal() || !attemptId.equals(task.attemptId)) {
                    continue;
                }
                task.progressPercent = Math.max(0, Math.min(100, progress));
                if ("COMPLETED".equals(remoteStatus)) {
                    task.status = TaskStatus.COMPLETED;
                    task.progressPercent = 100;
                    task.completedAtMs = now;
                    task.resultSummary = summary;
                    task.history.add(new TaskAttempt(attemptId, nodeId, TaskStatus.COMPLETED,
                            task.startedAtMs, now, summary));
                    completedByDedupKey.put(task.deduplicationKey, task.taskId);
                    activeDispatchLock.remove(task.deduplicationKey);
                    persistTaskLocked(task);
                    completionEvent = new ChaosEvent(now, nodeId, NodeEventType.TASK_COMPLETED,
                            "Tâche " + taskId + " terminée sur " + nodeId + " : " + summary,
                            -1L, "TASK_SERVICE");
                } else if ("FAILED".equals(remoteStatus)) {
                    task.resultSummary = summary;
                    persistTaskLocked(task);
                } else {
                    persistTaskLocked(task);
                }
            }
            if (completionEvent != null) {
                emitEvent(completionEvent);
            }
        }
    }

    public boolean cancelTask(String taskId) {
        MutableTask task = tasks.get(taskId);
        if (task == null) {
            return false;
        }
        String nodeToNotify;
        synchronized (task) {
            if (task.isTerminal()) {
                return false;
            }
            nodeToNotify = task.assignedNodeId;
            task.status = TaskStatus.CANCELLED;
            task.completedAtMs = System.currentTimeMillis();
            task.resultSummary = "Annulée par l'utilisateur";
            task.history.add(new TaskAttempt(task.attemptId, nodeToNotify, TaskStatus.CANCELLED,
                    task.startedAtMs, task.completedAtMs, "Annulée"));
            activeDispatchLock.remove(task.deduplicationKey);
            persistTaskLocked(task);
        }
        if (nodeToNotify != null && !nodeToNotify.isBlank()) {
            processManager.cancelTaskOnNode(nodeToNotify, taskId);
        }
        return true;
    }

    private String selectTargetNode(String preferredNodeId, String excludedNodeId) {
        if (preferredNodeId != null && !preferredNodeId.isBlank() && !preferredNodeId.equals(excludedNodeId)) {
            NodeInfo preferred = failureDetector.getNodeStatus(preferredNodeId);
            if (preferred != null && preferred.getState() == NodeState.ACTIVE && !preferred.isNetworkPartitioned()) {
                return preferredNodeId;
            }
        }
        Map<String, Integer> activeCounts = getActiveTaskCountByNode();
        return failureDetector.getNodeStatuses().stream()
                .filter(n -> n.getState() == NodeState.ACTIVE && !n.isNetworkPartitioned())
                .filter(n -> excludedNodeId == null || !excludedNodeId.equals(n.getNodeId()))
                .min(Comparator.comparingInt((NodeInfo n) -> activeCounts.getOrDefault(n.getNodeId(), 0))
                        .thenComparingInt(NodeInfo::getFailureCount))
                .map(NodeInfo::getNodeId)
                .orElse(null);
    }

    public Map<String, Integer> getActiveTaskCountByNode() {
        Map<String, Integer> counts = new HashMap<>();
        for (String id : ChaosConfig.NODE_IDS) {
            counts.put(id, 0);
        }
        for (MutableTask task : tasks.values()) {
            synchronized (task) {
                if ((task.status == TaskStatus.RUNNING || task.status == TaskStatus.REASSIGNED)
                        && task.assignedNodeId != null) {
                    counts.merge(task.assignedNodeId, 1, Integer::sum);
                }
            }
        }
        return counts;
    }

    public List<DistributedTask> getAllTasks() {
        List<DistributedTask> list = new ArrayList<>(tasks.size());
        for (MutableTask mt : tasks.values()) {
            synchronized (mt) {
                list.add(mt.snapshot());
            }
        }
        list.sort(Comparator.comparingLong(DistributedTask::createdAtMs).reversed());
        return list;
    }

    public TaskSummary getSummary() {
        int total = 0;
        int running = 0;
        int completed = 0;
        int failed = 0;
        int reassignedTasks = 0;
        for (MutableTask mt : tasks.values()) {
            synchronized (mt) {
                total++;
                switch (mt.status) {
                    case RUNNING, PENDING, REASSIGNED -> running++;
                    case COMPLETED -> completed++;
                    case FAILED -> failed++;
                    case CANCELLED -> { }
                }
                if (mt.retryCount > 0) {
                    reassignedTasks++;
                }
            }
        }
        return new TaskSummary(
                total,
                running,
                completed,
                failed,
                reassignedTasks,
                totalReassignedCount.get(),
                GUARANTEE_DESCRIPTION
        );
    }

    private void persistTaskLocked(MutableTask task) {
        if (persistence == null || !persistence.isAvailable()) {
            return;
        }
        String historyText = task.history.stream()
                .map(h -> h.attemptId() + "@" + h.nodeId() + ":" + h.outcome())
                .reduce((a, b) -> a + " ; " + b)
                .orElse("");
        persistence.upsertTask(
                task.taskId,
                task.attemptId,
                task.name,
                task.taskType.name(),
                task.assignedNodeId,
                task.status.name(),
                task.progressPercent,
                task.createdAtMs,
                task.startedAtMs,
                task.completedAtMs,
                task.retryCount,
                task.maxRetries,
                task.resultSummary,
                historyText
        );
    }

    private void emitEvent(ChaosEvent event) {
        if (eventSink != null) {
            eventSink.accept(event);
        }
    }

    @Override
    public void close() {
        poller.shutdownNow();
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static TaskStatus parseStatusSafe(String s) {
        try {
            return TaskStatus.valueOf(s);
        } catch (Exception e) {
            return TaskStatus.FAILED;
        }
    }

    private static TaskType parseTaskTypeSafe(String s) {
        try {
            return TaskType.valueOf(s);
        } catch (Exception e) {
            return TaskType.NUMERIC_COMPUTE;
        }
    }

    public record TaskSummary(
            int totalTasks,
            int runningTasks,
            int completedTasks,
            int failedTasks,
            int tasksWithReassignment,
            int totalReassignmentsCount,
            String guaranteeNote
    ) implements Serializable {
    }

    private static final class MutableTask {
        final String taskId;
        String attemptId;
        final String name;
        final TaskType taskType;
        String assignedNodeId;
        TaskStatus status;
        int progressPercent;
        final long createdAtMs;
        long startedAtMs;
        long completedAtMs;
        int retryCount;
        final int maxRetries;
        String resultSummary;
        final String deduplicationKey;
        int workloadSteps = 12;
        final List<TaskAttempt> history = new ArrayList<>();

        MutableTask(
                String taskId,
                String attemptId,
                String name,
                TaskType taskType,
                String assignedNodeId,
                TaskStatus status,
                int progressPercent,
                long createdAtMs,
                long startedAtMs,
                long completedAtMs,
                int retryCount,
                int maxRetries,
                String resultSummary,
                String deduplicationKey) {
            this.taskId = taskId;
            this.attemptId = attemptId;
            this.name = name;
            this.taskType = taskType;
            this.assignedNodeId = assignedNodeId;
            this.status = status;
            this.progressPercent = progressPercent;
            this.createdAtMs = createdAtMs;
            this.startedAtMs = startedAtMs;
            this.completedAtMs = completedAtMs;
            this.retryCount = retryCount;
            this.maxRetries = maxRetries;
            this.resultSummary = resultSummary;
            this.deduplicationKey = deduplicationKey;
        }

        boolean isTerminal() {
            return status == TaskStatus.COMPLETED || status == TaskStatus.FAILED || status == TaskStatus.CANCELLED;
        }

        DistributedTask snapshot() {
            return new DistributedTask(
                    taskId, attemptId, name, taskType, assignedNodeId, status, progressPercent,
                    createdAtMs, startedAtMs, completedAtMs, retryCount, maxRetries,
                    resultSummary, deduplicationKey, List.copyOf(history)
            );
        }
    }
}
