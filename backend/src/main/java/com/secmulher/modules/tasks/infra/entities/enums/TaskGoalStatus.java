package com.secmulher.modules.tasks.infra.entities.enums;

// Situação da meta. ON_HOLD (pausada, com motivo), COMPLETED e CANCELLED só por ação manual;
// concluir a meta exige todas as tarefas fechadas.
public enum TaskGoalStatus {
    ACTIVE("Em andamento"),
    ON_HOLD("Pausada"),
    COMPLETED("Concluída"),
    CANCELLED("Cancelada");

    private final String label;

    TaskGoalStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    // Concluída ou cancelada: fora do acompanhamento
    public boolean isClosed() {
        return this == COMPLETED || this == CANCELLED;
    }
}
