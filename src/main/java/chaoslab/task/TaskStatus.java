package chaoslab.task;

/**
 * États du cycle de vie d'une tâche distribuée ChaosLab 2.0.
 */
public enum TaskStatus {
    PENDING,
    RUNNING,
    REASSIGNED,
    COMPLETED,
    FAILED,
    CANCELLED
}
