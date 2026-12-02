package com.secmulher.modules.tasks.infra.entities.enums;

// Situação da tarefa, por precedência: fechada (COMPLETED / CANCELLED, manual) -> ON_HOLD (pausada, manual,
// com motivo) -> impedimento aberto BLOCKED -> espera aberta WAITING -> IN_PROGRESS se já iniciada, senão TODO.
public enum TaskStatus {
    TODO("A fazer"),
    IN_PROGRESS("Em andamento"),
    WAITING("Aguardando"),
    BLOCKED("Com impedimento"),
    ON_HOLD("Pausada"),
    COMPLETED("Concluída"),
    CANCELLED("Cancelada");

    private final String label;

    TaskStatus(String label) {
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
