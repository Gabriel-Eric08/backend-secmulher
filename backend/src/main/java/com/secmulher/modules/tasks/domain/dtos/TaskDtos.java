package com.secmulher.modules.tasks.domain.dtos;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.secmulher.modules.tasks.infra.entities.enums.TaskActivityKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskGoalStatus;
import com.secmulher.modules.tasks.infra.entities.enums.TaskPendencyKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskPriority;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class TaskDtos {
    private TaskDtos() {}

    public record UserSummary(UUID id, String name) {}

    public record GoalSummary(UUID id, String title, TaskGoalStatus status) {}

    public record TaskSummary(UUID id, String title, TaskStatus status) {}

    // O que o usuário logado pode fazer no módulo (sem contar o que libera ser responsável ou dono)
    public record AccessResponse(boolean canRead, boolean canCreate, boolean canUpdate, boolean canDelete) {}

    // Situação do prazo, calculada na consulta
    public enum DeadlineStatus {
        NO_DUE,    // sem prazo
        OK,        // dentro do prazo, fora da janela de alerta
        NEAR,      // vence dentro da janela de alerta (app.tasks.deadline-alert-days)
        OVERDUE,   // prazo já passou e não foi concluída
        CLOSED     // concluída ou cancelada: o prazo não se aplica mais
    }

    // Andamento calculado pelas tarefas (meta) ou subtarefas (tarefa). percent nulo = nada a contar
    public record Progress(long total, long completed, long cancelled, Integer percent) {}

    // ---------------------------------------------------------------- metas

    // No PUT, o corpo substitui os valores atuais (campo ausente = vazio).
    // comment: texto opcional que acompanha a alteração no histórico (só no PUT).
    public record GoalRequest(
        @NotBlank @Size(max = 255) String title,
        @Size(max = 10000) String description,
        UUID ownerUserId,
        LocalDate startDate,
        LocalDate dueDate,
        @Size(max = 2000) String comment
    ) {}

    public record GoalResponse(
        UUID id,
        String title,
        String description,
        UserSummary owner,
        LocalDate startDate,
        LocalDate dueDate,
        TaskGoalStatus status,
        String statusLabel,
        String holdReason,
        LocalDateTime onHoldSince,
        LocalDateTime lastActivityAt,
        Long idleDays,
        boolean idle,
        Long daysToDue,
        DeadlineStatus deadlineStatus,
        Progress progress,
        LocalDateTime completedAt,
        UserSummary completedBy,
        LocalDateTime cancelledAt,
        UserSummary cancelledBy,
        UUID createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
    ) {}

    // Meta com as tarefas, cada uma com as subtarefas
    public record GoalDetailResponse(GoalResponse goal, List<TaskResponse> tasks) {}

    public enum GoalSort {
        RECENT,    // última atividade mais recente primeiro (padrão)
        IDLE,      // parada há mais tempo primeiro
        DUE_DATE,  // prazo mais próximo primeiro (sem prazo no fim)
        TITLE      // título em ordem alfabética
    }

    public record GoalFilter(
        List<TaskGoalStatus> status,
        Boolean open,
        UUID ownerUserId,
        Boolean mine,
        Integer idleDays,
        Integer dueWithinDays,
        Boolean overdue,
        String q
    ) {}

    // ---------------------------------------------------------------- tarefas

    // Cadastro: parentId preenchido cria uma subtarefa (na meta da tarefa-mãe; goalId pode ficar vazio).
    // No PUT, goalId e parentId são ignorados (a tarefa não muda de meta nem de mãe), position vazio mantém
    // a ordem atual, e os demais campos substituem os valores atuais. comment: só no PUT.
    public record TaskRequest(
        UUID goalId,
        UUID parentId,
        @NotBlank @Size(max = 255) String title,
        @Size(max = 10000) String description,
        TaskPriority priority,
        LocalDate startDate,
        LocalDate dueDate,
        UUID responsibleUserId,
        @Size(max = 255) String responsibleName,
        @Min(value = 0, message = "não pode ser negativa") Integer position,
        @Size(max = 2000) String comment
    ) {}

    public record TaskResponse(
        UUID id,
        GoalSummary goal,
        TaskSummary parent,
        boolean subtask,
        String title,
        String description,
        TaskPriority priority,
        String priorityLabel,
        LocalDate startDate,
        LocalDate dueDate,
        TaskStatus status,
        String statusLabel,
        UserSummary responsibleUser,
        String responsibleName,
        Integer position,
        LocalDateTime startedAt,
        String holdReason,
        LocalDateTime onHoldSince,
        LocalDateTime lastActivityAt,
        Long idleDays,
        boolean idle,
        Long daysToDue,
        DeadlineStatus deadlineStatus,
        Integer openPendencies,
        LocalDateTime oldestOpenPendencyAt,
        Progress progress,
        LocalDateTime completedAt,
        UserSummary completedBy,
        LocalDateTime cancelledAt,
        UserSummary cancelledBy,
        UUID createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        // Só no detalhe (GET /tasks/{id} e GET /tasks/goals/{id}); nulo nas listagens e nas próprias subtarefas
        List<TaskResponse> subtasks
    ) {}

    public enum TaskLevel {
        ALL,      // tarefas e subtarefas (padrão)
        ROOT,     // só tarefas
        SUBTASK   // só subtarefas
    }

    public enum TaskSort {
        RECENT,           // última atividade mais recente primeiro (padrão)
        IDLE,             // parada há mais tempo primeiro
        DUE_DATE,         // prazo mais próximo primeiro (sem prazo no fim)
        PRIORITY,         // mais urgente primeiro, depois prazo
        POSITION,         // ordem definida na meta / tarefa-mãe
        OLDEST_PENDENCY   // pendência aberta mais antiga primeiro (sem pendência no fim)
    }

    public record TaskFilter(
        UUID goalId,
        UUID parentId,
        TaskLevel level,
        List<TaskStatus> status,
        Boolean open,
        Boolean pending,
        TaskPendencyKind pendencyKind,
        List<TaskPriority> priority,
        UUID responsibleUserId,
        String responsibleName,
        Boolean mine,
        Integer idleDays,
        Integer dueWithinDays,
        Boolean overdue,
        String q
    ) {}

    // Contadores do painel (tarefas e subtarefas)
    public record TaskSummaryResponse(
        long total,
        Map<TaskStatus, Long> byStatus,
        long open,
        long pending,
        long overdue,
        long nearDue,
        int deadlineAlertDays,
        long idle,
        int idleDays
    ) {}

    // Valores já usados, para montar os filtros do front. Com goalId, responsibleUsers e responsibleNames ficam
    // só com os da meta. responsibleNames: nomes de responsável (texto livre) já usados, para sugestões
    public record TaskOptionsResponse(
        List<GoalSummary> goals,
        List<UserSummary> responsibleUsers,
        List<String> responsibleNames,
        List<UserSummary> goalOwners
    ) {}

    // ---------------------------------------------------------------- acompanhamento

    // occurredAt: quando aconteceu (padrão agora; não pode ser no futuro)
    public record NoteRequest(
        @NotBlank @Size(max = 10000) String description,
        LocalDateTime occurredAt
    ) {}

    public record StartRequest(
        @Size(max = 10000) String description,
        LocalDateTime startedAt
    ) {}

    public record PendencyRequest(
        @NotNull TaskPendencyKind kind,
        @NotBlank @Size(max = 10000) String description,
        @Size(max = 255) String waitingOn,
        LocalDateTime openedAt
    ) {}

    public record ResolvePendencyRequest(
        @NotBlank @Size(max = 10000) String resolution,
        LocalDateTime resolvedAt
    ) {}

    public record CompleteRequest(
        @Size(max = 10000) String description,
        LocalDateTime completedAt
    ) {}

    // Usado para pausar, cancelar e reabrir
    public record ReasonRequest(
        @NotBlank @Size(max = 10000) String reason
    ) {}

    // Retomar: comentário opcional
    public record ResumeRequest(
        @Size(max = 10000) String description
    ) {}

    public record PendencyResponse(
        UUID id,
        UUID taskId,
        TaskPendencyKind kind,
        String kindLabel,
        String description,
        String waitingOn,
        boolean open,
        LocalDateTime openedAt,
        UserSummary openedBy,
        LocalDateTime resolvedAt,
        UserSummary resolvedBy,
        String resolution,
        Long daysOpen
    ) {}

    // task nulo = evento da própria meta
    public record ActivityResponse(
        UUID id,
        UUID goalId,
        TaskSummary task,
        boolean subtask,
        TaskActivityKind kind,
        String kindLabel,
        String description,
        Map<String, Object> changes,
        UUID pendencyId,
        UserSummary user,
        LocalDateTime occurredAt,
        LocalDateTime createdAt
    ) {}
}
