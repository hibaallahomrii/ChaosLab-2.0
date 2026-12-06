package chaoslab.ai;

import java.io.Serializable;

/**
 * Recommandation explicable d'action corrective soumise à validation humaine explicite.
 */
public record AIRecommendation(
        String id,
        ActionType actionType,
        String targetNodeId,
        String justification,
        String priority,
        String actionRisk,
        Status status,
        long createdAtMs,
        String evidenceSummary
) implements Serializable {

    public enum ActionType {
        RESTART_NODE,
        RESTORE_NODE,
        REASSIGN_TASKS,
        INCREASE_TIMEOUT,
        ISOLATE_NODE,
        RUN_DIAGNOSTIC
    }

    public enum Status {
        PENDING,
        ACCEPTED,
        REJECTED,
        EXECUTED,
        FAILED
    }

    public AIRecommendation withStatus(Status newStatus) {
        return new AIRecommendation(id, actionType, targetNodeId, justification, priority, actionRisk,
                newStatus, createdAtMs, evidenceSummary);
    }
}
