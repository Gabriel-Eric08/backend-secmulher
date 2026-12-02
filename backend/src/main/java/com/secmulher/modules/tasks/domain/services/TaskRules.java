package com.secmulher.modules.tasks.domain.services;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.secmulher.modules.core.domain.exceptions.BusinessException;
import com.secmulher.modules.core.domain.exceptions.FieldValidationException;
import com.secmulher.modules.core.domain.exceptions.NotFoundException;
import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.core.infra.repositories.UserRepository;
import com.secmulher.modules.tasks.infra.entities.TaskGoal;
import com.secmulher.modules.tasks.infra.entities.enums.TaskGoalStatus;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

// Regras e utilidades comuns aos serviços do módulo
final class TaskRules {
    static final List<TaskStatus> CLOSED_TASK = List.of(TaskStatus.COMPLETED, TaskStatus.CANCELLED);
    static final List<TaskStatus> PENDING_TASK = List.of(TaskStatus.WAITING, TaskStatus.BLOCKED);
    static final List<TaskGoalStatus> CLOSED_GOAL = List.of(TaskGoalStatus.COMPLETED, TaskGoalStatus.CANCELLED);

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private TaskRules() {}

    // Prazo da tarefa ou subtarefa não passa do prazo da meta (sem prazo de um dos lados, não há limite) (422)
    static void requireWithinGoalDue(TaskGoal goal, LocalDate dueDate, boolean subtask) {
        if (goal == null || goal.getDueDate() == null || dueDate == null) {
            return;
        }
        if (dueDate.isAfter(goal.getDueDate())) {
            throw new BusinessException("O prazo da " + (subtask ? "subtarefa" : "tarefa") + " (" + DATE.format(dueDate)
                + ") não pode passar do prazo da meta \"" + goal.getTitle() + "\" (" + DATE.format(goal.getDueDate()) + ")");
        }
    }

    // Prazo não pode ser antes do início (400)
    static void requirePeriod(LocalDate startDate, LocalDate dueDate) {
        if (startDate != null && dueDate != null && dueDate.isBefore(startDate)) {
            throw new FieldValidationException("Dados inválidos", Map.of("dueDate", "não pode ser antes do início"));
        }
    }

    // Responsável: manter o atual é sempre permitido; atribuir um novo exige usuário ativo (422)
    static User resolveUser(UserRepository userRepository, User current, UUID userId) {
        if (userId == null) {
            return null;
        }
        if (current != null && Objects.equals(current.getId(), userId)) {
            return current;
        }
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new NotFoundException("Usuário não encontrado: " + userId));
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new BusinessException("O usuário " + user.getName() + " está inativo e não pode ser responsável");
        }
        return user;
    }

    // Busca "contém", sem diferenciar maiúsculas, em qualquer um dos campos
    static void addContains(List<Predicate> predicates, CriteriaBuilder cb, List<Expression<String>> fields,
            String term) {
        String value = TaskMapper.normalize(term);
        if (value == null) {
            return;
        }
        String pattern = "%" + value.toLowerCase(Locale.ROOT)
            .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        predicates.add(cb.or(fields.stream()
            .map(field -> cb.like(cb.lower(field), pattern, '\\'))
            .toArray(Predicate[]::new)));
    }
}
