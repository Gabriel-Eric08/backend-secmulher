package com.secmulher.modules.tasks.domain.services;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.secmulher.modules.core.domain.access.CategoryAccess;
import com.secmulher.modules.core.domain.exceptions.BusinessException;
import com.secmulher.modules.core.domain.exceptions.FieldValidationException;
import com.secmulher.modules.core.domain.exceptions.NotFoundException;
import com.secmulher.modules.core.domain.services.ActivityService;
import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.core.infra.repositories.UserRepository;
import com.secmulher.modules.tasks.domain.access.TaskAccessService;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.AccessResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskFilter;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskLevel;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskOptionsResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskSort;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskSummaryResponse;
import com.secmulher.modules.tasks.infra.entities.Task;
import com.secmulher.modules.tasks.infra.entities.TaskGoal;
import com.secmulher.modules.tasks.infra.entities.TaskPendency;
import com.secmulher.modules.tasks.infra.entities.enums.TaskActivityKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskPendencyKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskPriority;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;
import com.secmulher.modules.tasks.infra.repositories.TaskGoalRepository;
import com.secmulher.modules.tasks.infra.repositories.TaskRepository;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

// Tarefas e subtarefas: consultas, painel e cadastro.
//   - subtarefa: informe parentId; fica na meta da tarefa-mãe e não pode ter subtarefas (422);
//   - criar tarefa exige criação na categoria ou ser dono da meta; criar subtarefa, criação na categoria ou
//     ser responsável pela tarefa-mãe ou dono da meta (403);
//   - não se cria tarefa em meta fechada nem subtarefa em tarefa fechada (422);
//   - alterar exige edição na categoria ou ser responsável (tarefa, tarefa-mãe ou meta) (403);
//   - tarefa fechada não é editada: reabra antes (422);
//   - prazo da tarefa ou subtarefa não passa do prazo da meta; prazo da subtarefa não passa do prazo da
//     tarefa-mãe, e o prazo da tarefa não fica antes do de uma subtarefa aberta (422); sem prazo de um dos
//     lados, não há limite;
//   - toda alteração de campo vai para o histórico com o valor antigo e o novo.
@Service
public class TaskService {
    private static final DateTimeFormatter DATE = TaskRules.DATE;

    final TaskRepository taskRepository;
    final TaskGoalRepository goalRepository;
    final UserRepository userRepository;
    final TaskTimeline timeline;
    final TaskAssembler assembler;
    final TaskMapper mapper;
    final TaskAccessService access;

    public TaskService(TaskRepository taskRepository, TaskGoalRepository goalRepository, UserRepository userRepository,
            TaskTimeline timeline, TaskAssembler assembler, TaskMapper mapper, TaskAccessService access) {
        this.taskRepository = taskRepository;
        this.goalRepository = goalRepository;
        this.userRepository = userRepository;
        this.timeline = timeline;
        this.assembler = assembler;
        this.mapper = mapper;
        this.access = access;
    }

    Task getTask(UUID id) {
        return taskRepository.findById(id).orElseThrow(() -> new NotFoundException("Tarefa não encontrada: " + id));
    }

    // ---------------------------------------------------------------- consultas

    @Transactional(readOnly = true)
    public AccessResponse myAccess() {
        CategoryAccess categoryAccess = access.access();
        return new AccessResponse(categoryAccess.canRead(), categoryAccess.canCreate(), categoryAccess.canUpdate(),
            categoryAccess.canDelete());
    }

    // Valores já usados nos filtros. goalId (opcional) limita os responsáveis aos das tarefas daquela meta.
    // Não há escopo por usuário no módulo: quem tem leitura vê todas as metas e tarefas
    @Transactional(readOnly = true)
    public TaskOptionsResponse options(UUID goalId) {
        access.requireRead();
        List<User> responsibles = goalId != null ? taskRepository.findResponsibleUsersByGoalId(goalId)
            : taskRepository.findResponsibleUsers();
        List<String> names = goalId != null ? taskRepository.findResponsibleNamesByGoalId(goalId)
            : taskRepository.findResponsibleNames();
        return new TaskOptionsResponse(
            goalRepository.findAllForOptions().stream().map(TaskMapper::goalSummary).toList(),
            responsibles.stream().map(TaskMapper::user).toList(),
            names,
            goalRepository.findOwners().stream().map(TaskMapper::user).toList()
        );
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> search(TaskFilter filter, TaskSort sort) {
        access.requireRead();
        UUID responsible = Boolean.TRUE.equals(filter.mine()) ? access.requireUser().getId() : filter.responsibleUserId();
        return assembler.tasks(taskRepository.findAll(spec(filter, responsible, true)), false).stream()
            .sorted(comparator(sort != null ? sort : TaskSort.RECENT))
            .toList();
    }

    // Tarefa com as subtarefas
    @Transactional(readOnly = true)
    public TaskResponse findById(UUID id) {
        access.requireRead();
        return assembler.task(getTask(id), true);
    }

    // Contadores para o painel (tarefas e subtarefas). goalId e responsável valem para todos os números
    @Transactional(readOnly = true)
    public TaskSummaryResponse summary(UUID goalId, UUID responsibleUserId, String responsibleName, Boolean mine) {
        access.requireRead();
        UUID responsible = Boolean.TRUE.equals(mine) ? access.requireUser().getId() : responsibleUserId;
        int idleDays = mapper.idleDays();
        int alertDays = mapper.deadlineAlertDays();

        Map<TaskStatus, Long> byStatus = new EnumMap<>(TaskStatus.class);
        for (TaskStatus status : TaskStatus.values()) {
            byStatus.put(status, count(scope(goalId, responsibleName, List.of(status), null, null, null), responsible));
        }
        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();
        long closed = byStatus.get(TaskStatus.COMPLETED) + byStatus.get(TaskStatus.CANCELLED);
        long pending = byStatus.get(TaskStatus.WAITING) + byStatus.get(TaskStatus.BLOCKED);
        return new TaskSummaryResponse(
            total,
            byStatus,
            total - closed,
            pending,
            count(scope(goalId, responsibleName, null, null, null, true), responsible),
            count(scope(goalId, responsibleName, null, null, alertDays, null), responsible),
            alertDays,
            count(scope(goalId, responsibleName, null, idleDays, null, null), responsible),
            idleDays
        );
    }

    private long count(TaskFilter filter, UUID responsible) {
        return taskRepository.count(spec(filter, responsible, false));
    }

    private static TaskFilter scope(UUID goalId, String responsibleName, List<TaskStatus> status, Integer idleDays,
            Integer dueWithinDays, Boolean overdue) {
        return new TaskFilter(goalId, null, TaskLevel.ALL, status, null, null, null, null, null, responsibleName, null,
            idleDays, dueWithinDays, overdue, null);
    }

    // ---------------------------------------------------------------- cadastro

    @Transactional
    public TaskResponse create(TaskRequest request) {
        TaskGoal goal;
        Task parent = null;
        User user;
        if (request.parentId() != null) {
            parent = getTask(request.parentId());
            if (parent.isSubtask()) {
                throw new BusinessException("\"" + parent.getTitle() + "\" já é uma subtarefa; subtarefa não pode ter "
                    + "subtarefas");
            }
            goal = parent.getGoal();
            if (request.goalId() != null && !request.goalId().equals(goal.getId())) {
                throw new BusinessException("A subtarefa fica na meta da tarefa-mãe (" + goal.getTitle() + ")");
            }
            user = access.requireCreateSubtask(parent);
            if (parent.getStatus().isClosed()) {
                throw new BusinessException("A tarefa-mãe está " + parent.getStatus().getLabel().toLowerCase(Locale.ROOT)
                    + " e não pode receber subtarefas. Reabra-a antes");
            }
        } else {
            if (request.goalId() == null) {
                throw new FieldValidationException("Dados inválidos", Map.of("goalId", "informe a meta da tarefa"));
            }
            goal = goalRepository.findById(request.goalId())
                .orElseThrow(() -> new NotFoundException("Meta não encontrada: " + request.goalId()));
            user = access.requireCreateIn(goal);
        }
        TaskGoalService.requireOpen(goal, "receber tarefas");
        TaskRules.requirePeriod(request.startDate(), request.dueDate());
        TaskRules.requireWithinGoalDue(goal, request.dueDate(), parent != null);
        requireWithinParentDue(parent, request.dueDate());

        LocalDateTime now = LocalDateTime.now();
        Task task = Task.builder()
            .goal(goal)
            .parent(parent)
            .priority(TaskPriority.MEDIUM)
            .status(TaskStatus.TODO)
            .lastActivityAt(now)
            .createdBy(user)
            .build();
        apply(task, request);
        if (task.getPosition() == null) {
            task.setPosition(parent != null ? taskRepository.nextSubtaskPosition(parent.getId())
                : taskRepository.nextRootPosition(goal.getId()));
        }
        taskRepository.saveAndFlush(task);
        timeline.recordTask(task, TaskActivityKind.CREATED,
            parent != null ? "Subtarefa cadastrada em \"" + parent.getTitle() + "\"" : "Tarefa cadastrada",
            null, null, user, now);
        taskRepository.saveAndFlush(task);
        return assembler.task(task, true);
    }

    // O corpo substitui os valores atuais (priority e position vazios mantêm os atuais).
    // Só os campos que mudaram entram no histórico
    @Transactional
    public TaskResponse update(UUID id, TaskRequest request) {
        Task task = taskRepository.findByIdForUpdate(id)
            .orElseThrow(() -> new NotFoundException("Tarefa não encontrada: " + id));
        User user = access.requireManage(task);
        TaskTrackingService.requireOpen(task, "ser editada");
        TaskRules.requirePeriod(request.startDate(), request.dueDate());
        TaskRules.requireWithinGoalDue(task.getGoal(), request.dueDate(), task.isSubtask());
        if (task.isSubtask()) {
            requireWithinParentDue(task.getParent(), request.dueDate());
        } else {
            requireSubtasksWithinDue(task, request.dueDate());
        }

        Map<String, Object> before = snapshot(task);
        apply(task, request);
        Map<String, Object> after = snapshot(task);
        Map<String, Object> changes = new LinkedHashMap<>();
        before.forEach((field, value) -> ActivityService.trackChange(changes, field, value, after.get(field)));

        String comment = TaskMapper.normalize(request.comment());
        LocalDateTime now = LocalDateTime.now();
        if (!changes.isEmpty()) {
            timeline.recordTask(task, TaskActivityKind.FIELD_UPDATE, comment, changes, null, user, now);
        } else if (comment != null) {
            timeline.recordTask(task, TaskActivityKind.NOTE, comment, null, null, user, now);
        }
        taskRepository.saveAndFlush(task);
        return assembler.task(task, true);
    }

    // Exclui a tarefa com subtarefas, pendências e histórico dela (em cascata)
    @Transactional
    public void delete(UUID id) {
        access.requireDelete();
        taskRepository.delete(getTask(id));
    }

    // Prazo da subtarefa não passa do prazo da tarefa-mãe (sem prazo de um dos lados, não há limite) (422)
    private static void requireWithinParentDue(Task parent, LocalDate dueDate) {
        if (parent == null || parent.getDueDate() == null || dueDate == null) {
            return;
        }
        if (dueDate.isAfter(parent.getDueDate())) {
            throw new BusinessException("O prazo da subtarefa (" + DATE.format(dueDate) + ") não pode passar do prazo da "
                + "tarefa-mãe \"" + parent.getTitle() + "\" (" + DATE.format(parent.getDueDate()) + ")");
        }
    }

    // Prazo da tarefa não pode ficar antes do prazo de uma subtarefa aberta (422)
    private void requireSubtasksWithinDue(Task task, LocalDate dueDate) {
        if (dueDate == null) {
            return;
        }
        List<Task> later = taskRepository.findByParentIdAndStatusNotInAndDueDateAfterOrderByDueDateDesc(task.getId(),
            TaskRules.CLOSED_TASK, dueDate);
        if (!later.isEmpty()) {
            Task last = later.getFirst();
            throw new BusinessException("O prazo da tarefa (" + DATE.format(dueDate) + ") não pode ficar antes do prazo de "
                + later.size() + " subtarefa(s) aberta(s). A mais tardia: \"" + last.getTitle() + "\" ("
                + DATE.format(last.getDueDate()) + "). Ajuste o prazo delas antes");
        }
    }

    private void apply(Task task, TaskRequest request) {
        task.setTitle(request.title().trim());
        task.setDescription(TaskMapper.normalize(request.description()));
        if (request.priority() != null) {
            task.setPriority(request.priority());
        }
        task.setStartDate(request.startDate());
        task.setDueDate(request.dueDate());
        task.setResponsibleUser(TaskRules.resolveUser(userRepository, task.getResponsibleUser(),
            request.responsibleUserId()));
        // Texto livre; sem ele, fica o nome do usuário vinculado (se houver)
        String name = TaskMapper.normalize(request.responsibleName());
        task.setResponsibleName(name != null ? name
            : task.getResponsibleUser() != null ? task.getResponsibleUser().getName() : null);
        if (request.position() != null) {
            task.setPosition(request.position());
        }
    }

    static Map<String, Object> snapshot(Task task) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("title", task.getTitle());
        values.put("description", task.getDescription());
        values.put("priority", task.getPriority());
        values.put("startDate", task.getStartDate());
        values.put("dueDate", task.getDueDate());
        values.put("responsibleName", task.getResponsibleName());
        values.put("position", task.getPosition());
        return values;
    }

    // ---------------------------------------------------------------- filtros e ordenação

    // idleDays, dueWithinDays e overdue só olham tarefas abertas. fetch = false nas contagens
    private static Specification<Task> spec(TaskFilter f, UUID responsible, boolean fetch) {
        return (root, query, cb) -> {
            if (fetch && query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("goal", JoinType.LEFT);
                root.fetch("parent", JoinType.LEFT);
                root.fetch("responsibleUser", JoinType.LEFT);
                root.fetch("completedBy", JoinType.LEFT);
                root.fetch("cancelledBy", JoinType.LEFT);
            }
            LocalDate today = LocalDate.now();
            List<Predicate> predicates = new ArrayList<>();
            Expression<TaskStatus> status = root.get("status");
            Predicate open = cb.not(status.in(TaskRules.CLOSED_TASK));

            if (f.goalId() != null) {
                predicates.add(cb.equal(root.get("goal").get("id"), f.goalId()));
            }
            if (f.parentId() != null) {
                predicates.add(cb.equal(root.get("parent").get("id"), f.parentId()));
            }
            TaskLevel level = f.level() != null ? f.level() : TaskLevel.ALL;
            if (level == TaskLevel.ROOT) {
                predicates.add(cb.isNull(root.get("parent")));
            } else if (level == TaskLevel.SUBTASK) {
                predicates.add(cb.isNotNull(root.get("parent")));
            }
            if (f.status() != null && !f.status().isEmpty()) {
                predicates.add(status.in(f.status()));
            }
            if (f.open() != null) {
                predicates.add(f.open() ? open : cb.not(open));
            }
            if (f.pending() != null) {
                Predicate pending = status.in(TaskRules.PENDING_TASK);
                predicates.add(f.pending() ? pending : cb.not(pending));
            }
            if (f.pendencyKind() != null) {
                predicates.add(cb.exists(openPendency(root, query.subquery(UUID.class), cb, f.pendencyKind())));
            }
            if (f.priority() != null && !f.priority().isEmpty()) {
                predicates.add(root.get("priority").in(f.priority()));
            }
            if (responsible != null) {
                predicates.add(cb.equal(root.get("responsibleUser").get("id"), responsible));
            }
            String name = TaskMapper.normalize(f.responsibleName());
            if (name != null) {
                predicates.add(cb.equal(cb.lower(root.get("responsibleName")), name.toLowerCase(Locale.ROOT)));
            }
            if (f.idleDays() != null) {
                // Parada há pelo menos N dias: última atividade antes do início de (hoje - N + 1)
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
            TaskRules.addContains(predicates, cb,
                List.of(root.get("title"), root.get("description"), root.get("responsibleName")), f.q());
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static Subquery<UUID> openPendency(Root<Task> root, Subquery<UUID> subquery, CriteriaBuilder cb,
            TaskPendencyKind kind) {
        Root<TaskPendency> pendency = subquery.from(TaskPendency.class);
        return subquery.select(pendency.get("id")).where(
            cb.equal(pendency.get("task"), root),
            cb.equal(pendency.get("kind"), kind),
            cb.isNull(pendency.get("resolvedAt")));
    }

    private static Comparator<TaskResponse> comparator(TaskSort sort) {
        Comparator<TaskResponse> byRecent = Comparator.comparing(TaskResponse::lastActivityAt, Comparator.reverseOrder());
        Comparator<TaskResponse> byDue = Comparator.comparing(TaskResponse::dueDate,
            Comparator.nullsLast(Comparator.naturalOrder()));
        return switch (sort) {
            case RECENT -> byRecent;
            case IDLE -> Comparator.comparing(TaskResponse::lastActivityAt);
            case DUE_DATE -> byDue.thenComparing(byRecent);
            case PRIORITY -> Comparator.comparing(TaskResponse::priority, Comparator.reverseOrder())
                .thenComparing(byDue).thenComparing(byRecent);
            // Lista plana: meta, tarefas antes das subtarefas, posição (a árvore vem em GET /tasks/goals/{id})
            case POSITION -> Comparator.comparing((TaskResponse t) -> t.goal().title().toLowerCase(Locale.ROOT))
                .thenComparing(t -> t.goal().id())
                .thenComparing(TaskResponse::subtask)
                .thenComparing(TaskResponse::position)
                .thenComparing(TaskResponse::createdAt, Comparator.nullsLast(Comparator.naturalOrder()));
            case OLDEST_PENDENCY -> Comparator.comparing(TaskResponse::oldestOpenPendencyAt,
                Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(byRecent);
        };
    }
}
