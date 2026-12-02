package com.secmulher.modules.tasks.infra.repositories;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.tasks.infra.entities.Task;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;

import jakarta.persistence.LockModeType;

public interface TaskRepository extends JpaRepository<Task, UUID>, JpaSpecificationExecutor<Task> {

    // Atividades e pendências travam a tarefa, para duas pessoas não recalcularem o status ao mesmo tempo
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Task t where t.id = :id")
    Optional<Task> findByIdForUpdate(UUID id);

    // Tarefas da meta (sem as subtarefas), na ordem definida
    @Query("""
        select t from Task t left join fetch t.responsibleUser
        where t.goal.id = :goalId and t.parent is null
        order by t.position, t.createdAt
        """)
    List<Task> findRootTasksByGoalId(UUID goalId);

    // Subtarefas de uma tarefa, na ordem definida
    @Query("""
        select t from Task t left join fetch t.responsibleUser
        where t.parent.id = :parentId
        order by t.position, t.createdAt
        """)
    List<Task> findSubtasks(UUID parentId);

    // Subtarefas de várias tarefas (listagem)
    @Query("""
        select t from Task t left join fetch t.responsibleUser
        where t.parent.id in :parentIds
        order by t.position, t.createdAt
        """)
    List<Task> findSubtasksOf(Collection<UUID> parentIds);

    // Concluir a meta exige todas as tarefas fechadas; concluir a tarefa, todas as subtarefas fechadas
    boolean existsByGoalIdAndStatusNotIn(UUID goalId, Collection<TaskStatus> statuses);

    boolean existsByParentIdAndStatusNotIn(UUID parentId, Collection<TaskStatus> statuses);

    // Tarefas e subtarefas ainda abertas (cancelamento em cascata)
    List<Task> findByGoalIdAndStatusNotIn(UUID goalId, Collection<TaskStatus> statuses);

    List<Task> findByParentIdAndStatusNotIn(UUID parentId, Collection<TaskStatus> statuses);

    // Tarefas e subtarefas abertas da meta com prazo depois da data informada, o maior prazo primeiro
    List<Task> findByGoalIdAndStatusNotInAndDueDateAfterOrderByDueDateDesc(UUID goalId,
        Collection<TaskStatus> statuses, LocalDate date);

    // Subtarefas abertas com prazo depois da data informada, o maior prazo primeiro
    List<Task> findByParentIdAndStatusNotInAndDueDateAfterOrderByDueDateDesc(UUID parentId,
        Collection<TaskStatus> statuses, LocalDate date);

    // Progresso: [id da meta ou da tarefa-mãe, status, quantidade]
    @Query("""
        select t.goal.id, t.status, count(t) from Task t
        where t.goal.id in :goalIds and t.parent is null
        group by t.goal.id, t.status
        """)
    List<Object[]> countRootTasksByGoalAndStatus(Collection<UUID> goalIds);

    @Query("""
        select t.parent.id, t.status, count(t) from Task t
        where t.parent.id in :parentIds
        group by t.parent.id, t.status
        """)
    List<Object[]> countSubtasksByParentAndStatus(Collection<UUID> parentIds);

    // Responsáveis já usados (filtros do front): em todas as tarefas ou só nas de uma meta
    @Query("select distinct u from Task t join t.responsibleUser u order by u.name")
    List<User> findResponsibleUsers();

    @Query("select distinct u from Task t join t.responsibleUser u where t.goal.id = :goalId order by u.name")
    List<User> findResponsibleUsersByGoalId(UUID goalId);

    // Nomes de responsável (texto livre) já usados: sugestões ao atribuir e filtro do front
    @Query("select distinct t.responsibleName from Task t where t.responsibleName is not null order by t.responsibleName")
    List<String> findResponsibleNames();

    @Query("""
        select distinct t.responsibleName from Task t
        where t.responsibleName is not null and t.goal.id = :goalId order by t.responsibleName
        """)
    List<String> findResponsibleNamesByGoalId(UUID goalId);

    // Próxima posição livre dentro da meta (tarefas) ou da tarefa-mãe (subtarefas)
    @Query("select coalesce(max(t.position) + 1, 0) from Task t where t.goal.id = :goalId and t.parent is null")
    int nextRootPosition(UUID goalId);

    @Query("select coalesce(max(t.position) + 1, 0) from Task t where t.parent.id = :parentId")
    int nextSubtaskPosition(UUID parentId);
}
