package com.secmulher.modules.tasks.domain.services;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ActivityResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.DeadlineStatus;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalSummary;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.PendencyResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.Progress;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskSummary;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.UserSummary;
import com.secmulher.modules.tasks.infra.entities.Task;
import com.secmulher.modules.tasks.infra.entities.TaskActivity;
import com.secmulher.modules.tasks.infra.entities.TaskGoal;
import com.secmulher.modules.tasks.infra.entities.TaskPendency;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;

// Conversões para a API e campos calculados (dias parada, prazo, progresso)
@Component
public class TaskMapper {
    // Sem atividade há pelo menos N dias -> parada
    private final int idleDays;
    // Prazo em até N dias -> NEAR
    private final int deadlineAlertDays;

    public TaskMapper(@Value("${app.tasks.idle-days:7}") int idleDays,
            @Value("${app.tasks.deadline-alert-days:3}") int deadlineAlertDays) {
        this.idleDays = idleDays;
        this.deadlineAlertDays = deadlineAlertDays;
    }

    public int idleDays() {
        return idleDays;
    }

    public int deadlineAlertDays() {
        return deadlineAlertDays;
    }

    static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static UserSummary user(User user) {
        return user != null ? new UserSummary(user.getId(), user.getName()) : null;
    }

    static GoalSummary goalSummary(TaskGoal goal) {
        return goal != null ? new GoalSummary(goal.getId(), goal.getTitle(), goal.getStatus()) : null;
    }

    static TaskSummary taskSummary(Task task) {
        return task != null ? new TaskSummary(task.getId(), task.getTitle(), task.getStatus()) : null;
    }

    // Contagem por status -> andamento. Canceladas não entram no percentual
    static Progress progress(Map<TaskStatus, Long> counts) {
        if (counts == null || counts.isEmpty()) {
            return new Progress(0, 0, 0, null);
        }
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        long completed = counts.getOrDefault(TaskStatus.COMPLETED, 0L);
        long cancelled = counts.getOrDefault(TaskStatus.CANCELLED, 0L);
        long counted = total - cancelled;
        Integer percent = counted > 0 ? (int) Math.floor(completed * 100.0 / counted) : null;
        return new Progress(total, completed, cancelled, percent);
    }

    DeadlineStatus deadlineStatus(boolean closed, LocalDate dueDate, LocalDate today) {
        if (closed) {
            return DeadlineStatus.CLOSED;
        }
        if (dueDate == null) {
            return DeadlineStatus.NO_DUE;
        }
        long days = ChronoUnit.DAYS.between(today, dueDate);
        if (days < 0) {
            return DeadlineStatus.OVERDUE;
        }
        return days <= deadlineAlertDays ? DeadlineStatus.NEAR : DeadlineStatus.OK;
    }

    private static Long daysBetween(LocalDate from, LocalDate to) {
        return from != null && to != null ? ChronoUnit.DAYS.between(from, to) : null;
    }

    public GoalResponse goal(TaskGoal g, Map<TaskStatus, Long> taskCounts) {
        LocalDate today = LocalDate.now();
        boolean closed = g.getStatus().isClosed();
        long idle = ChronoUnit.DAYS.between(g.getLastActivityAt().toLocalDate(), today);
        return new GoalResponse(
            g.getId(),
            g.getTitle(),
            g.getDescription(),
            user(g.getOwner()),
            g.getStartDate(),
            g.getDueDate(),
            g.getStatus(),
            g.getStatus().getLabel(),
            g.getHoldReason(),
            g.getOnHoldSince(),
            g.getLastActivityAt(),
            idle,
            !closed && idle >= idleDays,
            daysBetween(today, g.getDueDate()),
            deadlineStatus(closed, g.getDueDate(), today),
            progress(taskCounts),
            g.getCompletedAt(),
            user(g.getCompletedBy()),
            g.getCancelledAt(),
            user(g.getCancelledBy()),
            g.getCreatedBy() != null ? g.getCreatedBy().getId() : null,
            g.getCreatedAt(),
            g.getUpdatedAt()
        );
    }

    // openPendencies: pendências abertas da tarefa, da mais antiga para a mais nova
    public TaskResponse task(Task t, List<TaskPendency> openPendencies, Map<TaskStatus, Long> subtaskCounts,
            List<TaskResponse> subtasks) {
        LocalDate today = LocalDate.now();
        boolean closed = t.getStatus().isClosed();
        long idle = ChronoUnit.DAYS.between(t.getLastActivityAt().toLocalDate(), today);
        return new TaskResponse(
            t.getId(),
            goalSummary(t.getGoal()),
            taskSummary(t.getParent()),
            t.isSubtask(),
            t.getTitle(),
            t.getDescription(),
            t.getPriority(),
            t.getPriority().getLabel(),
            t.getStartDate(),
            t.getDueDate(),
            t.getStatus(),
            t.getStatus().getLabel(),
            user(t.getResponsibleUser()),
            t.getResponsibleName(),
            t.getPosition(),
            t.getStartedAt(),
            t.getHoldReason(),
            t.getOnHoldSince(),
            t.getLastActivityAt(),
            idle,
            !closed && idle >= idleDays,
            daysBetween(today, t.getDueDate()),
            deadlineStatus(closed, t.getDueDate(), today),
            openPendencies.size(),
            openPendencies.isEmpty() ? null : openPendencies.getFirst().getOpenedAt(),
            t.isSubtask() ? null : progress(subtaskCounts),
            t.getCompletedAt(),
            user(t.getCompletedBy()),
            t.getCancelledAt(),
            user(t.getCancelledBy()),
            t.getCreatedBy() != null ? t.getCreatedBy().getId() : null,
            t.getCreatedAt(),
            t.getUpdatedAt(),
            subtasks
        );
    }

    static PendencyResponse pendency(TaskPendency p) {
        LocalDateTime end = p.getResolvedAt() != null ? p.getResolvedAt() : LocalDateTime.now();
        return new PendencyResponse(
            p.getId(),
            p.getTask().getId(),
            p.getKind(),
            p.getKind().getLabel(),
            p.getDescription(),
            p.getWaitingOn(),
            p.isOpen(),
            p.getOpenedAt(),
            user(p.getOpenedBy()),
            p.getResolvedAt(),
            user(p.getResolvedBy()),
            p.getResolution(),
            ChronoUnit.DAYS.between(p.getOpenedAt().toLocalDate(), end.toLocalDate())
        );
    }

    static ActivityResponse activity(TaskActivity a) {
        Task task = a.getTask();
        return new ActivityResponse(
            a.getId(),
            a.getGoal().getId(),
            taskSummary(task),
            task != null && task.isSubtask(),
            a.getKind(),
            a.getKind().getLabel(),
            a.getDescription(),
            a.getChanges(),
            a.getPendency() != null ? a.getPendency().getId() : null,
            user(a.getUser()),
            a.getOccurredAt(),
            a.getCreatedAt()
        );
    }
}
