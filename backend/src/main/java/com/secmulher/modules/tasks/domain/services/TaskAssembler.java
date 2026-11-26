package com.secmulher.modules.tasks.domain.services;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalDetailResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskResponse;
import com.secmulher.modules.tasks.infra.entities.Task;
import com.secmulher.modules.tasks.infra.entities.TaskGoal;
import com.secmulher.modules.tasks.infra.entities.TaskPendency;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;
import com.secmulher.modules.tasks.infra.repositories.TaskPendencyRepository;
import com.secmulher.modules.tasks.infra.repositories.TaskRepository;

// Monta as respostas de metas e tarefas carregando pendências abertas, contagens e subtarefas em lote
// (algumas consultas por listagem, nunca uma por item)
@Component
public class TaskAssembler {
    final TaskRepository taskRepository;
    final TaskPendencyRepository pendencyRepository;
    final TaskMapper mapper;

    public TaskAssembler(TaskRepository taskRepository, TaskPendencyRepository pendencyRepository, TaskMapper mapper) {
        this.taskRepository = taskRepository;
        this.pendencyRepository = pendencyRepository;
        this.mapper = mapper;
    }

    public List<GoalResponse> goals(List<TaskGoal> goals) {
        if (goals.isEmpty()) {
            return List.of();
        }
        Map<UUID, Map<TaskStatus, Long>> counts = group(
            taskRepository.countRootTasksByGoalAndStatus(goals.stream().map(TaskGoal::getId).toList()));
        return goals.stream().map(goal -> mapper.goal(goal, counts.get(goal.getId()))).toList();
    }

    public GoalResponse goal(TaskGoal goal) {
        return goals(List.of(goal)).getFirst();
    }

    // Meta com as tarefas na ordem definida, cada uma com as subtarefas
    public GoalDetailResponse detail(TaskGoal goal) {
        return new GoalDetailResponse(goal(goal), tasks(taskRepository.findRootTasksByGoalId(goal.getId()), true));
    }

    // withSubtasks: inclui as subtarefas de cada tarefa (detalhe). Subtarefas nunca trazem subtarefas
    public List<TaskResponse> tasks(List<Task> tasks, boolean withSubtasks) {
        if (tasks.isEmpty()) {
            return List.of();
        }
        List<UUID> rootIds = tasks.stream().filter(t -> !t.isSubtask()).map(Task::getId).toList();
        Map<UUID, List<Task>> subtasks = withSubtasks && !rootIds.isEmpty()
            ? taskRepository.findSubtasksOf(rootIds).stream().collect(Collectors.groupingBy(t -> t.getParent().getId()))
            : Map.of();
        Map<UUID, Map<TaskStatus, Long>> counts = rootIds.isEmpty() ? Map.of()
            : group(taskRepository.countSubtasksByParentAndStatus(rootIds));

        List<UUID> allIds = Stream.concat(tasks.stream(), subtasks.values().stream().flatMap(List::stream))
            .map(Task::getId).toList();
        Map<UUID, List<TaskPendency>> open = pendencyRepository.findOpenByTaskIds(allIds).stream()
            .collect(Collectors.groupingBy(p -> p.getTask().getId()));

        return tasks.stream().map(task -> {
            List<TaskResponse> children = null;
            if (withSubtasks && !task.isSubtask()) {
                children = subtasks.getOrDefault(task.getId(), List.of()).stream()
                    .map(sub -> mapper.task(sub, open.getOrDefault(sub.getId(), List.of()), null, null))
                    .toList();
            }
            return mapper.task(task, open.getOrDefault(task.getId(), List.of()), counts.get(task.getId()), children);
        }).toList();
    }

    public TaskResponse task(Task task, boolean withSubtasks) {
        return tasks(List.of(task), withSubtasks).getFirst();
    }

    // Linhas [id, status, quantidade] -> id -> status -> quantidade
    private static Map<UUID, Map<TaskStatus, Long>> group(Collection<Object[]> rows) {
        Map<UUID, Map<TaskStatus, Long>> result = new HashMap<>();
        for (Object[] row : rows) {
            result.computeIfAbsent((UUID) row[0], id -> new EnumMap<>(TaskStatus.class))
                .put((TaskStatus) row[1], ((Number) row[2]).longValue());
        }
        return result;
    }
}
