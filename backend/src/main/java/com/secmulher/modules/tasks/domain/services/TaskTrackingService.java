package com.secmulher.modules.tasks.domain.services;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.secmulher.modules.core.domain.exceptions.BusinessException;
import com.secmulher.modules.core.domain.exceptions.NotFoundException;
import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.tasks.domain.access.TaskAccessService;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ActivityResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.CompleteRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.NoteRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.PendencyRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.PendencyResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ReasonRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ResolvePendencyRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ResumeRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.StartRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskResponse;
import com.secmulher.modules.tasks.infra.entities.Task;
import com.secmulher.modules.tasks.infra.entities.TaskPendency;
import com.secmulher.modules.tasks.infra.entities.enums.TaskActivityKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;
import com.secmulher.modules.tasks.infra.repositories.TaskActivityRepository;
import com.secmulher.modules.tasks.infra.repositories.TaskPendencyRepository;
import com.secmulher.modules.tasks.infra.repositories.TaskRepository;

// Acompanhamento da tarefa: anotações, início, pendências (impedimentos e esperas), pausa, conclusão,
// cancelamento e reabertura. Cada ação trava a tarefa, grava a atividade e recalcula o status
// (pausada -> impedimento -> espera -> iniciada -> a fazer).
// Exige edição na categoria ou ser responsável pela tarefa, pela tarefa-mãe ou dono da meta (403).
// Regras:
//   - tarefa fechada não recebe pendência, início nem pausa (422); anotação é sempre permitida;
//   - iniciar uma subtarefa inicia junto a tarefa-mãe que ainda não foi iniciada;
//   - concluir exige zero pendências abertas e todas as subtarefas fechadas (422); concluir tira a pausa;
//   - cancelar encerra as pendências abertas e cancela as subtarefas abertas;
//   - reabrir só tarefa fechada, com a meta aberta e (subtarefa) a tarefa-mãe aberta (422).
@Service
public class TaskTrackingService {
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    final TaskRepository taskRepository;
    final TaskPendencyRepository pendencyRepository;
    final TaskActivityRepository activityRepository;
    final TaskTimeline timeline;
    final TaskAssembler assembler;
    final TaskAccessService access;

    public TaskTrackingService(TaskRepository taskRepository, TaskPendencyRepository pendencyRepository,
            TaskActivityRepository activityRepository, TaskTimeline timeline, TaskAssembler assembler,
            TaskAccessService access) {
        this.taskRepository = taskRepository;
        this.pendencyRepository = pendencyRepository;
        this.activityRepository = activityRepository;
        this.timeline = timeline;
        this.assembler = assembler;
        this.access = access;
    }

    private Task lockTask(UUID id) {
        return taskRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Tarefa não encontrada: " + id));
    }

    static void requireOpen(Task task, String action) {
        if (task.getStatus().isClosed()) {
            throw new BusinessException("A " + (task.isSubtask() ? "subtarefa" : "tarefa") + " está "
                + task.getStatus().getLabel().toLowerCase(Locale.ROOT) + " e não pode " + action + ". Reabra-a antes");
        }
    }

    private TaskResponse save(Task task) {
        taskRepository.saveAndFlush(task);
        return assembler.task(task, true);
    }

    private Task getTask(UUID id) {
        return taskRepository.findById(id).orElseThrow(() -> new NotFoundException("Tarefa não encontrada: " + id));
    }

    // ---------------------------------------------------------------- consultas

    // Eventos da tarefa e das subtarefas, mais recente primeiro
    @Transactional(readOnly = true)
    public List<ActivityResponse> timeline(UUID id) {
        access.requireRead();
        getTask(id);
        return activityRepository.findTaskTimeline(id).stream().map(TaskMapper::activity).toList();
    }

    // open: true = só abertas, false = só resolvidas, nulo = todas (mais recentes primeiro)
    @Transactional(readOnly = true)
    public List<PendencyResponse> pendencies(UUID id, Boolean open) {
        access.requireRead();
        getTask(id);
        return pendencyRepository.findByTaskId(id).stream()
            .filter(p -> open == null || p.isOpen() == open)
            .map(TaskMapper::pendency)
            .toList();
    }

    // ---------------------------------------------------------------- atividades

    @Transactional
    public TaskResponse addNote(UUID id, NoteRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        timeline.recordTask(task, TaskActivityKind.NOTE, request.description().trim(), null, null, user,
            TaskTimeline.when(request.occurredAt(), "occurredAt"));
        return save(task);
    }

    @Transactional
    public TaskResponse start(UUID id, StartRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        requireOpen(task, "ser iniciada");
        if (task.getStartedAt() != null) {
            throw new BusinessException("A tarefa já foi iniciada em " + WHEN.format(task.getStartedAt()));
        }
        LocalDateTime startedAt = TaskTimeline.when(request.startedAt(), "startedAt");
        markStarted(task, user, startedAt, TaskMapper.normalize(request.description()));

        Task parent = task.getParent();
        if (parent != null && parent.getStartedAt() == null && !parent.getStatus().isClosed()) {
            markStarted(parent, user, startedAt, "Iniciada junto com a subtarefa \"" + task.getTitle() + "\"");
            taskRepository.save(parent);
        }
        return save(task);
    }

    private void markStarted(Task task, User user, LocalDateTime startedAt, String description) {
        task.setStartedAt(startedAt);
        Map<String, Object> changes = timeline.refreshStatus(task);
        timeline.recordTask(task, TaskActivityKind.STARTED, description, changes, null, user, startedAt);
    }

    @Transactional
    public PendencyResponse openPendency(UUID id, PendencyRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        requireOpen(task, "receber pendências");
        LocalDateTime openedAt = TaskTimeline.when(request.openedAt(), "openedAt");

        TaskPendency pendency = pendencyRepository.save(TaskPendency.builder()
            .task(task)
            .kind(request.kind())
            .description(request.description().trim())
            .waitingOn(TaskMapper.normalize(request.waitingOn()))
            .openedAt(openedAt)
            .openedBy(user)
            .build());
        Map<String, Object> changes = timeline.refreshStatus(task);
        String description = request.kind().getLabel() + ": " + pendency.getDescription()
            + (pendency.getWaitingOn() != null ? " (" + pendency.getWaitingOn() + ")" : "");
        timeline.recordTask(task, TaskActivityKind.PENDENCY_OPENED, description, changes, pendency, user, openedAt);
        taskRepository.saveAndFlush(task);
        return TaskMapper.pendency(pendency);
    }

    @Transactional
    public PendencyResponse resolvePendency(UUID id, UUID pendencyId, ResolvePendencyRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        TaskPendency pendency = pendencyRepository.findById(pendencyId)
            .filter(p -> p.getTask().getId().equals(id))
            .orElseThrow(() -> new NotFoundException("Pendência não encontrada nesta tarefa: " + pendencyId));
        if (!pendency.isOpen()) {
            throw new BusinessException("A pendência já foi resolvida em " + WHEN.format(pendency.getResolvedAt()));
        }
        LocalDateTime resolvedAt = TaskTimeline.when(request.resolvedAt(), "resolvedAt");
        if (resolvedAt.isBefore(pendency.getOpenedAt())) {
            throw new BusinessException("A resolução (" + WHEN.format(resolvedAt) + ") não pode ser antes da abertura da "
                + "pendência (" + WHEN.format(pendency.getOpenedAt()) + ")");
        }

        pendency.setResolvedAt(resolvedAt);
        pendency.setResolvedBy(user);
        pendency.setResolution(request.resolution().trim());
        pendencyRepository.save(pendency);
        Map<String, Object> changes = timeline.refreshStatus(task);
        timeline.recordTask(task, TaskActivityKind.PENDENCY_RESOLVED,
            "Pendência resolvida (" + pendency.getKind().getLabel().toLowerCase(Locale.ROOT) + "): "
                + pendency.getResolution(), changes, pendency, user, resolvedAt);
        taskRepository.saveAndFlush(task);
        return TaskMapper.pendency(pendency);
    }

    // ---------------------------------------------------------------- pausa

    @Transactional
    public TaskResponse hold(UUID id, ReasonRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        requireOpen(task, "ser pausada");
        if (task.getOnHoldSince() != null) {
            throw new BusinessException("A tarefa já está pausada desde " + WHEN.format(task.getOnHoldSince()));
        }
        LocalDateTime now = LocalDateTime.now();
        task.setHoldReason(request.reason().trim());
        task.setOnHoldSince(now);
        Map<String, Object> changes = timeline.refreshStatus(task);
        timeline.recordTask(task, TaskActivityKind.PUT_ON_HOLD, task.getHoldReason(), changes, null, user, now);
        return save(task);
    }

    @Transactional
    public TaskResponse resume(UUID id, ResumeRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        if (task.getOnHoldSince() == null || task.getStatus().isClosed()) {
            throw new BusinessException("A tarefa está " + task.getStatus().getLabel().toLowerCase(Locale.ROOT)
                + "; só tarefas pausadas podem ser retomadas");
        }
        task.setHoldReason(null);
        task.setOnHoldSince(null);
        Map<String, Object> changes = timeline.refreshStatus(task);
        timeline.recordTask(task, TaskActivityKind.RESUMED, TaskMapper.normalize(request.description()), changes, null,
            user, LocalDateTime.now());
        return save(task);
    }

    // ---------------------------------------------------------------- ciclo de vida

    @Transactional
    public TaskResponse complete(UUID id, CompleteRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        requireOpen(task, "ser concluída");
        List<TaskPendency> open = pendencyRepository.findByTaskIdAndResolvedAtIsNullOrderByOpenedAtAsc(id);
        if (!open.isEmpty()) {
            throw new BusinessException("A tarefa tem " + open.size() + " pendência(s) aberta(s) e não pode ser "
                + "concluída. Resolva-as antes (a mais antiga: " + open.getFirst().getDescription() + ")");
        }
        List<Task> openSubtasks = taskRepository.findByParentIdAndStatusNotIn(id, TaskRules.CLOSED_TASK);
        if (!openSubtasks.isEmpty()) {
            throw new BusinessException("A tarefa tem " + openSubtasks.size() + " subtarefa(s) em aberto e não pode ser "
                + "concluída. Conclua ou cancele antes (ex.: " + openSubtasks.getFirst().getTitle() + ")");
        }
        LocalDateTime completedAt = TaskTimeline.when(request.completedAt(), "completedAt");

        Map<String, Object> changes = new LinkedHashMap<>();
        TaskTimeline.trackStatus(changes, task.getStatus(), TaskStatus.COMPLETED);
        task.setStatus(TaskStatus.COMPLETED);
        task.setHoldReason(null);
        task.setOnHoldSince(null);
        task.setCompletedAt(completedAt);
        task.setCompletedBy(user);
        timeline.recordTask(task, TaskActivityKind.COMPLETED, TaskMapper.normalize(request.description()), changes, null,
            user, completedAt);
        return save(task);
    }

    @Transactional
    public TaskResponse cancel(UUID id, ReasonRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        requireOpen(task, "ser cancelada");
        LocalDateTime now = LocalDateTime.now();
        String reason = request.reason().trim();

        List<Task> openSubtasks = task.isSubtask() ? List.of()
            : taskRepository.findByParentIdAndStatusNotIn(id, TaskRules.CLOSED_TASK);
        for (Task subtask : openSubtasks) {
            timeline.cancel(subtask, user, "Cancelada junto com a tarefa-mãe: " + reason, now);
        }
        taskRepository.saveAll(openSubtasks);
        timeline.cancel(task, user, openSubtasks.isEmpty() ? reason
            : reason + " (" + openSubtasks.size() + " subtarefa(s) aberta(s) cancelada(s) junto)", now);
        return save(task);
    }

    @Transactional
    public TaskResponse reopen(UUID id, ReasonRequest request) {
        Task task = lockTask(id);
        User user = access.requireManage(task);
        if (!task.getStatus().isClosed()) {
            throw new BusinessException("A tarefa está " + task.getStatus().getLabel().toLowerCase(Locale.ROOT)
                + "; só tarefas concluídas ou canceladas podem ser reabertas");
        }
        TaskGoalService.requireOpen(task.getGoal(), "ter tarefas reabertas");
        Task parent = task.getParent();
        if (parent != null && parent.getStatus().isClosed()) {
            throw new BusinessException("A tarefa-mãe \"" + parent.getTitle() + "\" está "
                + parent.getStatus().getLabel().toLowerCase(Locale.ROOT) + ". Reabra-a antes");
        }
        TaskStatus before = task.getStatus();
        task.setStatus(TaskStatus.TODO);
        task.setCompletedAt(null);
        task.setCompletedBy(null);
        task.setCancelledAt(null);
        task.setCancelledBy(null);
        timeline.refreshStatus(task);
        Map<String, Object> changes = new LinkedHashMap<>();
        TaskTimeline.trackStatus(changes, before, task.getStatus());
        timeline.recordTask(task, TaskActivityKind.REOPENED, request.reason().trim(), changes, null, user,
            LocalDateTime.now());
        return save(task);
    }
}
