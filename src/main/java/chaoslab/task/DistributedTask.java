package chaoslab.task;

import java.io.Serializable;
import java.util.List;

/**
 * Snapshot immuable d'une tâche distribuée avec son identifiant unique, son attemptId courant,
 * son historique d'exécution et sa clé de déduplication (garantie documentée : at-least-once avec déduplication).
 */
public record DistributedTask(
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
        String deduplicationKey,
        List<TaskAttempt> executionHistory
) implements Serializable {
}
