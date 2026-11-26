package com.secmulher.modules.tasks.infra.entities;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.tasks.infra.entities.enums.TaskActivityKind;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Registro imutável do histórico de atividades: todas as colunas são updatable = false.
// goal sempre preenchido (o histórico da meta junta os eventos dela e das tarefas); task nulo = evento da meta.
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Table(name = "task_activities")
@Entity
public class TaskActivity {

    @Id
    @GeneratedValue(strategy = jakarta.persistence.GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "goal_id", nullable = false, updatable = false)
    private TaskGoal goal;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id", updatable = false)
    private Task task;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 30, updatable = false)
    private TaskActivityKind kind;

    @Column(name = "description", columnDefinition = "text", updatable = false)
    private String description;

    // Ex: {"dueDate": {"antigo": "2026-12-01", "novo": "2026-12-15"}}
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "changes", columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> changes;

    // Pendência aberta ou resolvida por este registro (PENDENCY_OPENED / PENDENCY_RESOLVED)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pendency_id", updatable = false)
    private TaskPendency pendency;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", updatable = false)
    private User user;

    // Quando a atividade aconteceu (pode ser anterior ao registro no sistema)
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private LocalDateTime occurredAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
