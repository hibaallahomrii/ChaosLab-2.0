package chaoslab.api;

import chaoslab.api.dto.ApiResponse;
import chaoslab.coordinator.CoordinatorEngine;
import chaoslab.task.DistributedTask;
import chaoslab.task.TaskManagementService;
import chaoslab.task.TaskType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Contrôleur REST SOA pour la soumission, le suivi, l'annulation et la réaffectation des tâches distribuées.
 */
@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final CoordinatorEngine engine;

    public TaskController(CoordinatorEngine engine) {
        this.engine = engine;
    }

    @GetMapping
    public ApiResponse<List<DistributedTask>> listTasks() {
        return ApiResponse.ok("Liste des tâches distribuées", engine.getTaskManagementService().getAllTasks());
    }

    @GetMapping("/summary")
    public ApiResponse<TaskManagementService.TaskSummary> getSummary() {
        return ApiResponse.ok("Résumé d'exécution et tolérance aux pannes",
                engine.getTaskManagementService().getSummary());
    }

    @PostMapping("/submit")
    public ApiResponse<DistributedTask> submitTask(@RequestBody TaskSubmissionRequest request) {
        TaskType type = TaskType.NUMERIC_COMPUTE;
        if (request.taskType() != null && !request.taskType().isBlank()) {
            type = TaskType.valueOf(request.taskType().trim().toUpperCase());
        }
        DistributedTask task = engine.getTaskManagementService().submitTask(
                request.name(),
                type,
                request.preferredNodeId(),
                request.workloadSteps(),
                request.deduplicationKey()
        );
        return ApiResponse.ok("Tâche distribuée soumise", task);
    }

    @PostMapping("/demo-batch")
    public ApiResponse<List<DistributedTask>> submitDemoBatch() {
        List<DistributedTask> created = engine.getTaskManagementService().submitDemoBatch();
        return ApiResponse.ok("Lot de tâches de démonstration soumis", created);
    }

    @PostMapping("/{taskId}/cancel")
    public ApiResponse<Boolean> cancelTask(@PathVariable("taskId") String taskId) {
        boolean cancelled = engine.getTaskManagementService().cancelTask(taskId);
        return ApiResponse.ok(cancelled ? "Tâche annulée" : "Tâche déjà terminée ou introuvable", cancelled);
    }

    public record TaskSubmissionRequest(
            String name,
            String taskType,
            String preferredNodeId,
            int workloadSteps,
            String deduplicationKey
    ) {
    }
}
