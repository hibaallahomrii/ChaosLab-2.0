package chaoslab.task;

import java.io.Serializable;

/**
 * Trace d'une tentative d'exécution sur un nœud donné (numéro d'attempt distinct).
 */
public record TaskAttempt(
        String attemptId,
        String nodeId,
        TaskStatus outcome,
        long startedAtMs,
        long endedAtMs,
        String detail
) implements Serializable {
}
