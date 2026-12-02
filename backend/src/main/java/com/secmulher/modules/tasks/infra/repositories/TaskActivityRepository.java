package com.secmulher.modules.tasks.infra.repositories;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.secmulher.modules.tasks.infra.entities.TaskActivity;

public interface TaskActivityRepository extends JpaRepository<TaskActivity, UUID> {

    // Histórico da meta: eventos da meta e de todas as tarefas dela, mais recente primeiro
    @Query("""
        select a from TaskActivity a
        left join fetch a.user left join fetch a.task left join fetch a.pendency
        where a.goal.id = :goalId
        order by a.occurredAt desc, a.createdAt desc
        """)
    List<TaskActivity> findGoalTimeline(UUID goalId);

    // Histórico da tarefa: eventos dela e das subtarefas, mais recente primeiro
    @Query("""
        select a from TaskActivity a
        left join fetch a.user left join fetch a.task t left join fetch a.pendency
        where t.id = :taskId or t.parent.id = :taskId
        order by a.occurredAt desc, a.createdAt desc
        """)
    List<TaskActivity> findTaskTimeline(UUID taskId);
}
