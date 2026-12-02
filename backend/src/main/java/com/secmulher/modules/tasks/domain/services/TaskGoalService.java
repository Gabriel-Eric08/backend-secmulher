package com.secmulher.modules.tasks.domain.services;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.secmulher.modules.core.domain.exceptions.BusinessException;
import com.secmulher.modules.core.domain.exceptions.NotFoundException;
import com.secmulher.modules.core.domain.services.ActivityService;
import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.core.infra.repositories.UserRepository;
import com.secmulher.modules.tasks.domain.access.TaskAccessService;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ActivityResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.CompleteRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalDetailResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalFilter;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalSort;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.NoteRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ReasonRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ResumeRequest;
import com.secmulher.modules.tasks.infra.entities.Task;
import com.secmulher.modules.tasks.infra.entities.TaskGoal;
import com.secmulher.modules.tasks.infra.entities.enums.TaskActivityKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskGoalStatus;
import com.secmulher.modules.tasks.infra.repositories.TaskActivityRepository;
import com.secmulher.modules.tasks.infra.repositories.TaskGoalRepository;
import com.secmulher.modules.tasks.infra.repositories.TaskRepository;

import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;

// Metas: consultas, cadastro e ciclo de vida.
//   - alterar, anotar, pausar, retomar, concluir, cancelar e reabrir exigem edição na categoria ou ser o dono (403);
//   - meta concluída ou cancelada não é editada nem pausada: reabra antes (422); anotação é sempre permitida;
//   - o prazo da meta não fica antes do prazo de uma tarefa ou subtarefa aberta (422);
//   - pausar só meta em andamento, retomar só meta pausada (422);
//   - concluir exige todas as tarefas fechadas (422);
//   - cancelar cancela junto as tarefas e subtarefas abertas (encerrando as pendências delas);
//   - reabrir só meta concluída ou cancelada; volta para ACTIVE e as tarefas ficam como estão.
@Service
public class TaskGoalService {
    final TaskGoalRepository goalRepository;
    final TaskRepository taskRepository;
    final TaskActivityRepository activityRepository;
    final UserRepository userRepository;
    final TaskTimeline timeline;
    final TaskAssembler assembler;
    final TaskMapper mapper;
    final TaskAccessService access;

    public TaskGoalService(TaskGoalRepository goalRepository, TaskRepository taskRepository,
            TaskActivityRepository activityRepository, UserRepository userRepository, TaskTimeline timeline,
            TaskAssembler assembler, TaskMapper mapper, TaskAccessService access) {
        this.goalRepository = goalRepository;
        this.taskRepository = taskRepository;
        this.activityRepository = activityRepository;
        this.userRepository = userRepository;
        this.timeline = timeline;
        this.assembler = assembler;
        this.mapper = mapper;
        this.access = access;
    }

    TaskGoal getGoal(UUID id) {
        return goalRepository.findById(id).orElseThrow(() -> new NotFoundException("Meta não encontrada: " + id));
    }

    private TaskGoal lockGoal(UUID id) {
        return goalRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Meta não encontrada: " + id));
    }

    static void requireOpen(TaskGoal goal, String action) {
        if (goal.getStatus().isClosed()) {
            throw new BusinessException("A meta está " + goal.getStatus().getLabel().toLowerCase(Locale.ROOT)
                + " e não pode " + action + ". Reabra-a antes");
        }
    }

    private GoalResponse save(TaskGoal goal) {
        goalRepository.saveAndFlush(goal);
        return assembler.goal(goal);
    }

    // ---------------------------------------------------------------- consultas

    @Transactional(readOnly = true)
    public List<GoalResponse> search(GoalFilter filter, GoalSort sort) {
        access.requireRead();
        UUID owner = Boolean.TRUE.equals(filter.mine()) ? access.requireUser().getId() : filter.ownerUserId();
        return assembler.goals(goalRepository.findAll(spec(filter, owner))).stream()
            .sorted(comparator(sort != null ? sort : GoalSort.RECENT))
            .toList();
    }

    @Transactional(readOnly = true)
    public GoalDetailResponse findById(UUID id) {
        access.requireRead();
        return assembler.detail(getGoal(id));
    }

    // Eventos da meta e de todas as tarefas dela, mais recente primeiro
    @Transactional(readOnly = true)
    public List<ActivityResponse> timeline(UUID id) {
        access.requireRead();
        getGoal(id);
        return activityRepository.findGoalTimeline(id).stream().map(TaskMapper::activity).toList();
    }

    // ---------------------------------------------------------------- cadastro

    @Transactional
    public GoalResponse create(GoalRequest request) {
        User user = access.requireCreate();
        TaskRules.requirePeriod(request.startDate(), request.dueDate());
        LocalDateTime now = LocalDateTime.now();
        TaskGoal goal = TaskGoal.builder()
            .status(TaskGoalStatus.ACTIVE)
            .lastActivityAt(now)
            .createdBy(user)
            .build();
        apply(goal, request);
        goalRepository.saveAndFlush(goal);
        timeline.recordGoal(goal, TaskActivityKind.CREATED, "Meta cadastrada", null, user, now);
        return save(goal);
    }

    // O corpo substitui os valores atuais. Só os campos que mudaram entram no histórico
    @Transactional
    public GoalResponse update(UUID id, GoalRequest request) {
        TaskGoal goal = lockGoal(id);
        User user = access.requireManage(goal);
        requireOpen(goal, "ser editada");
        TaskRules.requirePeriod(request.startDate(), request.dueDate());
        requireTasksWithinDue(goal, request.dueDate());

        Map<String, Object> before = snapshot(goal);
        apply(goal, request);
        Map<String, Object> after = snapshot(goal);
        Map<String, Object> changes = new LinkedHashMap<>();
        before.forEach((field, value) -> ActivityService.trackChange(changes, field, value, after.get(field)));

        String comment = TaskMapper.normalize(request.comment());
        LocalDateTime now = LocalDateTime.now();
        if (!changes.isEmpty()) {
            timeline.recordGoal(goal, TaskActivityKind.FIELD_UPDATE, comment, changes, user, now);
        } else if (comment != null) {
            timeline.recordGoal(goal, TaskActivityKind.NOTE, comment, null, user, now);
        }
        return save(goal);
    }

    // Exclui a meta com tarefas, subtarefas, pendências e histórico (em cascata)
    @Transactional
    public void delete(UUID id) {
        access.requireDelete();
        goalRepository.delete(getGoal(id));
    }

    // Prazo da meta não pode ficar antes do prazo de uma tarefa ou subtarefa aberta (422)
    private void requireTasksWithinDue(TaskGoal goal, LocalDate dueDate) {
        if (dueDate == null) {
            return;
        }
        List<Task> later = taskRepository.findByGoalIdAndStatusNotInAndDueDateAfterOrderByDueDateDesc(goal.getId(),
            TaskRules.CLOSED_TASK, dueDate);
        if (!later.isEmpty()) {
            Task last = later.getFirst();
            throw new BusinessException("O prazo da meta (" + TaskRules.DATE.format(dueDate) + ") não pode ficar antes do "
                + "prazo de " + later.size() + " tarefa(s) ou subtarefa(s) aberta(s). A mais tardia: \"" + last.getTitle()
                + "\" (" + TaskRules.DATE.format(last.getDueDate()) + "). Ajuste o prazo delas antes");
        }
    }

    private void apply(TaskGoal goal, GoalRequest request) {
        goal.setTitle(request.title().trim());
        goal.setDescription(TaskMapper.normalize(request.description()));
        goal.setOwner(TaskRules.resolveUser(userRepository, goal.getOwner(), request.ownerUserId()));
        goal.setStartDate(request.startDate());
        goal.setDueDate(request.dueDate());
    }

    static Map<String, Object> snapshot(TaskGoal goal) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("title", goal.getTitle());
        values.put("description", goal.getDescription());
        values.put("owner", goal.getOwner() != null ? goal.getOwner().getName() : null);
        values.put("startDate", goal.getStartDate());
        values.put("dueDate", goal.getDueDate());
        return values;
    }

    // ---------------------------------------------------------------- acompanhamento

    @Transactional
    public GoalResponse addNote(UUID id, NoteRequest request) {
        TaskGoal goal = lockGoal(id);
        User user = access.requireManage(goal);
        timeline.recordGoal(goal, TaskActivityKind.NOTE, request.description().trim(), null, user,
            TaskTimeline.when(request.occurredAt(), "occurredAt"));
        return save(goal);
    }

    @Transactional
    public GoalResponse hold(UUID id, ReasonRequest request) {
        TaskGoal goal = lockGoal(id);
        User user = access.requireManage(goal);
        requireOpen(goal, "ser pausada");
        if (goal.getStatus() == TaskGoalStatus.ON_HOLD) {
            throw new BusinessException("A meta já está pausada desde " + goal.getOnHoldSince().toLocalDate());
        }
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> changes = new LinkedHashMap<>();
        TaskTimeline.trackStatus(changes, goal.getStatus(), TaskGoalStatus.ON_HOLD);
        goal.setStatus(TaskGoalStatus.ON_HOLD);
        goal.setHoldReason(request.reason().trim());
        goal.setOnHoldSince(now);
        timeline.recordGoal(goal, TaskActivityKind.PUT_ON_HOLD, goal.getHoldReason(), changes, user, now);
        return save(goal);
    }

    @Transactional
    public GoalResponse resume(UUID id, ResumeRequest request) {
        TaskGoal goal = lockGoal(id);
        User user = access.requireManage(goal);
        if (goal.getStatus() != TaskGoalStatus.ON_HOLD) {
            throw new BusinessException("A meta está " + goal.getStatus().getLabel().toLowerCase(Locale.ROOT)
                + "; só metas pausadas podem ser retomadas");
        }
        Map<String, Object> changes = new LinkedHashMap<>();
        TaskTimeline.trackStatus(changes, goal.getStatus(), TaskGoalStatus.ACTIVE);
        goal.setStatus(TaskGoalStatus.ACTIVE);
        goal.setHoldReason(null);
        goal.setOnHoldSince(null);
        timeline.recordGoal(goal, TaskActivityKind.RESUMED, TaskMapper.normalize(request.description()), changes, user,
            LocalDateTime.now());
        return save(goal);
    }

    @Transactional
    public GoalResponse complete(UUID id, CompleteRequest request) {
        TaskGoal goal = lockGoal(id);
        User user = access.requireManage(goal);
        requireOpen(goal, "ser concluída");
        List<Task> open = taskRepository.findByGoalIdAndStatusNotIn(id, TaskRules.CLOSED_TASK);
        if (!open.isEmpty()) {
            throw new BusinessException("A meta tem " + open.size() + " tarefa(s) ou subtarefa(s) em aberto e não pode "
                + "ser concluída. Conclua ou cancele antes (ex.: " + open.getFirst().getTitle() + ")");
        }
        LocalDateTime completedAt = TaskTimeline.when(request.completedAt(), "completedAt");
        Map<String, Object> changes = new LinkedHashMap<>();
        TaskTimeline.trackStatus(changes, goal.getStatus(), TaskGoalStatus.COMPLETED);
        goal.setStatus(TaskGoalStatus.COMPLETED);
        goal.setHoldReason(null);
        goal.setOnHoldSince(null);
        goal.setCompletedAt(completedAt);
        goal.setCompletedBy(user);
        timeline.recordGoal(goal, TaskActivityKind.COMPLETED, TaskMapper.normalize(request.description()), changes,
            user, completedAt);
        return save(goal);
    }

    @Transactional
    public GoalResponse cancel(UUID id, ReasonRequest request) {
        TaskGoal goal = lockGoal(id);
        User user = access.requireManage(goal);
        requireOpen(goal, "ser cancelada");
        LocalDateTime now = LocalDateTime.now();
        String reason = request.reason().trim();

        List<Task> open = taskRepository.findByGoalIdAndStatusNotIn(id, TaskRules.CLOSED_TASK);
        for (Task task : open) {
            timeline.cancel(task, user, "Cancelada junto com a meta: " + reason, now);
        }
        taskRepository.saveAll(open);

        Map<String, Object> changes = new LinkedHashMap<>();
        TaskTimeline.trackStatus(changes, goal.getStatus(), TaskGoalStatus.CANCELLED);
        goal.setStatus(TaskGoalStatus.CANCELLED);
        goal.setHoldReason(null);
        goal.setOnHoldSince(null);
        goal.setCancelledAt(now);
        goal.setCancelledBy(user);
        String description = open.isEmpty() ? reason
            : reason + " (" + open.size() + " tarefa(s) e subtarefa(s) aberta(s) cancelada(s) junto)";
        timeline.recordGoal(goal, TaskActivityKind.CANCELLED, description, changes, user, now);
        return save(goal);
    }

    @Transactional
    public GoalResponse reopen(UUID id, ReasonRequest request) {
        TaskGoal goal = lockGoal(id);
        User user = access.requireManage(goal);
        if (!goal.getStatus().isClosed()) {
            throw new BusinessException("A meta está " + goal.getStatus().getLabel().toLowerCase(Locale.ROOT)
                + "; só metas concluídas ou canceladas podem ser reabertas");
        }
        Map<String, Object> changes = new LinkedHashMap<>();
        TaskTimeline.trackStatus(changes, goal.getStatus(), TaskGoalStatus.ACTIVE);
        goal.setStatus(TaskGoalStatus.ACTIVE);
        goal.setCompletedAt(null);
        goal.setCompletedBy(null);
        goal.setCancelledAt(null);
        goal.setCancelledBy(null);
        timeline.recordGoal(goal, TaskActivityKind.REOPENED, request.reason().trim(), changes, user, LocalDateTime.now());
        return save(goal);
    }

    // ---------------------------------------------------------------- filtros e ordenação

    // idleDays, dueWithinDays e overdue só olham metas abertas
    private static Specification<TaskGoal> spec(GoalFilter f, UUID owner) {
        return (root, query, cb) -> {
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("owner", JoinType.LEFT);
                root.fetch("completedBy", JoinType.LEFT);
                root.fetch("cancelledBy", JoinType.LEFT);
            }
            LocalDate today = LocalDate.now();
            List<Predicate> predicates = new ArrayList<>();
            Expression<TaskGoalStatus> status = root.get("status");
            Predicate open = cb.not(status.in(TaskRules.CLOSED_GOAL));

            if (f.status() != null && !f.status().isEmpty()) {
                predicates.add(status.in(f.status()));
            }
            if (f.open() != null) {
                predicates.add(f.open() ? open : cb.not(open));
            }
            if (owner != null) {
                predicates.add(cb.equal(root.get("owner").get("id"), owner));
            }
            if (f.idleDays() != null) {
                LocalDateTime limit = today.minusDays(Math.max(f.idleDays(), 0) - 1L).atStartOfDay();
                predicates.add(cb.lessThan(root.get("lastActivityAt"), limit));
                predicates.add(open);
            }
            if (f.dueWithinDays() != null) {
                predicates.add(cb.between(root.get("dueDate"), today, today.plusDays(Math.max(f.dueWithinDays(), 0))));
                predicates.add(open);
            }
            if (f.overdue() != null) {
                Predicate overdue = cb.and(cb.isNotNull(root.get("dueDate")), cb.lessThan(root.get("dueDate"), today), open);
                predicates.add(f.overdue() ? overdue : cb.not(overdue));
            }
            TaskRules.addContains(predicates, cb, List.of(root.get("title"), root.get("description")), f.q());
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static Comparator<GoalResponse> comparator(GoalSort sort) {
        Comparator<GoalResponse> byRecent = Comparator.comparing(GoalResponse::lastActivityAt, Comparator.reverseOrder());
        return switch (sort) {
            case RECENT -> byRecent;
            case IDLE -> Comparator.comparing(GoalResponse::lastActivityAt);
            case DUE_DATE -> Comparator.comparing(GoalResponse::dueDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(byRecent);
            case TITLE -> Comparator.comparing((GoalResponse g) -> g.title().toLowerCase(Locale.ROOT));
        };
    }
}
