package com.secmulher.modules.tasks.infra.repositories;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.tasks.infra.entities.TaskGoal;

import jakarta.persistence.LockModeType;

public interface TaskGoalRepository extends JpaRepository<TaskGoal, UUID>, JpaSpecificationExecutor<TaskGoal> {

    // Concluir, pausar e cancelar travam a meta, para não correr junto com mudanças nas tarefas dela
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from TaskGoal g where g.id = :id")
    Optional<TaskGoal> findByIdForUpdate(UUID id);

    // Valores já usados, para os filtros do front
    @Query("select g from TaskGoal g order by lower(g.title)")
    List<TaskGoal> findAllForOptions();

    @Query("select distinct u from TaskGoal g join g.owner u order by u.name")
    List<User> findOwners();
}
