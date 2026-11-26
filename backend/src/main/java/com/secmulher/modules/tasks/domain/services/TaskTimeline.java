package com.secmulher.modules.tasks.domain.services;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.secmulher.modules.core.domain.exceptions.FieldValidationException;
import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.tasks.infra.entities.Task;
import com.secmulher.modules.tasks.infra.entities.TaskActivity;
import com.secmulher.modules.tasks.infra.entities.TaskGoal;
import com.secmulher.modules.tasks.infra.entities.TaskPendency;
import com.secmulher.modules.tasks.infra.entities.enums.TaskActivityKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskPendencyKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;
import com.secmulher.modules.tasks.infra.repositories.TaskActivityRepository;
import com.secmulher.modules.tasks.infra.repositories.TaskPendencyRepository;

// Histórico e status. Toda atividade passa por aqui: grava o registro imutável e avança last_activity_at
// da tarefa, da tarefa-mãe e da meta (nunca para trás, mesmo com registro retroativo).
@Component
public class TaskTimeline {
    // Tolerância para relógios fora de sincronia ao validar datas informadas
    private static final long FUTURE_TOLERANCE_MINUTES = 5;

    final TaskActivityRepository activityRepository;
    final TaskPendencyRepository pendencyRepository;

    public TaskTimeline(TaskActivityRepository activityRepository, TaskPendencyRepository pendencyRepository) {
        this.activityRepository = activityRepository;
        this.pendencyRepository = pendencyRepository;
    }

    // Data informada (ou agora), sem aceitar data no futuro
    static LocalDateTime when(LocalDateTime informed, String field) {
        LocalDateTime now = LocalDateTime.now();
        if (informed == null) {
            return now;
        }
        if (informed.isAfter(now.plusMinutes(FUTURE_TOLERANCE_MINUTES))) {
            throw new FieldValidationException("Dados inválidos", Map.of(field, "não pode ser no futuro"));
        }
        return informed;
    }

    // Evento da própria meta
    TaskActivity recordGoal(TaskGoal goal, TaskActivityKind kind, String description, Map<String, Object> changes,
            User user, LocalDateTime occurredAt) {
        touch(goal, occurredAt);
        return save(goal, null, kind, description, changes, null, user, occurredAt);
    }

    // Evento de uma tarefa ou subtarefa
    TaskActivity recordTask(Task task, TaskActivityKind kind, String description, Map<String, Object> changes,
            TaskPendency pendency, User user, LocalDateTime occurredAt) {
        if (task.getLastActivityAt() == null || occurredAt.isAfter(task.getLastActivityAt())) {
            task.setLastActivityAt(occurredAt);
        }
        Task parent = task.getParent();
        if (parent != null && occurredAt.isAfter(parent.getLastActivityAt())) {
            parent.setLastActivityAt(occurredAt);
        }
        touch(task.getGoal(), occurredAt);
        return save(task.getGoal(), task, kind, description, changes, pendency, user, occurredAt);
    }

    private static void touch(TaskGoal goal, LocalDateTime occurredAt) {
        if (goal.getLastActivityAt() == null || occurredAt.isAfter(goal.getLastActivityAt())) {
            goal.setLastActivityAt(occurredAt);
        }
    }

    private TaskActivity save(TaskGoal goal, Task task, TaskActivityKind kind, String description,
            Map<String, Object> changes, TaskPendency pendency, User user, LocalDateTime occurredAt) {
        return activityRepository.save(TaskActivity.builder()
            .goal(goal)
            .task(task)
            .kind(kind)
            .description(description)
            .changes(changes == null || changes.isEmpty() ? null : changes)
            .pendency(pendency)
            .user(user)
            .occurredAt(occurredAt)
            .build());
    }

    // Recalcula o status de uma tarefa aberta e devolve a mudança ({"status": {"antigo", "novo"}}) para
    // entrar no registro da atividade. Precedência: pausada -> impedimento -> espera -> iniciada -> a fazer.
    // Concluída/cancelada não muda.
    Map<String, Object> refreshStatus(Task task) {
        Map<String, Object> changes = new LinkedHashMap<>();
        if (task.getStatus() != null && task.getStatus().isClosed()) {
            return changes;
        }
        TaskStatus next;
        if (task.getOnHoldSince() != null) {
            next = TaskStatus.ON_HOLD;
        } else {
            pendencyRepository.flush();
            if (pendencyRepository.existsByTaskIdAndKindAndResolvedAtIsNull(task.getId(), TaskPendencyKind.IMPEDIMENT)) {
                next = TaskStatus.BLOCKED;
            } else if (pendencyRepository.existsByTaskIdAndKindAndResolvedAtIsNull(task.getId(), TaskPendencyKind.WAITING)) {
                next = TaskStatus.WAITING;
            } else {
                next = task.getStartedAt() != null ? TaskStatus.IN_PROGRESS : TaskStatus.TODO;
            }
        }
        trackStatus(changes, task.getStatus(), next);
        task.setStatus(next);
        return changes;
    }

    // Cancela uma tarefa aberta: encerra as pendências abertas, tira a pausa e registra no histórico.
    // Devolve quantas pendências foram encerradas. Quem chama cuida das subtarefas.
    int cancel(Task task, User user, String reason, LocalDateTime now) {
        List<TaskPendency> open = pendencyRepository.findByTaskIdAndResolvedAtIsNullOrderByOpenedAtAsc(task.getId());
        for (TaskPendency pendency : open) {
            pendency.setResolvedAt(now.isBefore(pendency.getOpenedAt()) ? pendency.getOpenedAt() : now);
            pendency.setResolvedBy(user);
            pendency.setResolution("Encerrada no cancelamento: " + reason);
        }
        pendencyRepository.saveAll(open);

        Map<String, Object> changes = new LinkedHashMap<>();
        trackStatus(changes, task.getStatus(), TaskStatus.CANCELLED);
        task.setStatus(TaskStatus.CANCELLED);
        task.setHoldReason(null);
        task.setOnHoldSince(null);
        task.setCancelledAt(now);
        task.setCancelledBy(user);
        String description = open.isEmpty() ? reason
            : reason + " (" + open.size() + " pendência(s) aberta(s) encerrada(s) junto)";
        recordTask(task, TaskActivityKind.CANCELLED, description, changes, null, user, now);
        return open.size();
    }

    static void trackStatus(Map<String, Object> changes, Enum<?> before, Enum<?> after) {
        if (Objects.equals(before, after)) {
            return;
        }
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("antigo", before != null ? before.name() : null);
        change.put("novo", after != null ? after.name() : null);
        changes.put("status", change);
    }
}
