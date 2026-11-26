package com.secmulher.modules.tasks.infra.repositories;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.secmulher.modules.tasks.infra.entities.TaskPendency;
import com.secmulher.modules.tasks.infra.entities.enums.TaskPendencyKind;

public interface TaskPendencyRepository extends JpaRepository<TaskPendency, UUID> {

    @Query("""
        select p from TaskPendency p
        left join fetch p.openedBy left join fetch p.resolvedBy
        where p.task.id = :taskId
        order by p.openedAt desc
        """)
    List<TaskPendency> findByTaskId(UUID taskId);

    // Pendências abertas da tarefa, da mais antiga para a mais nova
    List<TaskPendency> findByTaskIdAndResolvedAtIsNullOrderByOpenedAtAsc(UUID taskId);

    // Pendências abertas de várias tarefas (listagem), da mais antiga para a mais nova
    @Query("""
        select p from TaskPendency p
        where p.task.id in :taskIds and p.resolvedAt is null
        order by p.openedAt asc
        """)
    List<TaskPendency> findOpenByTaskIds(Collection<UUID> taskIds);

    boolean existsByTaskIdAndResolvedAtIsNull(UUID taskId);

    boolean existsByTaskIdAndKindAndResolvedAtIsNull(UUID taskId, TaskPendencyKind kind);
}
