package com.secmulher.modules.tasks.infra.entities.enums;

// Prioridade da tarefa (a ordem dos valores é a ordem de importância, da menor para a maior)
public enum TaskPriority {
    LOW("Baixa"),
    MEDIUM("Média"),
    HIGH("Alta"),
    URGENT("Urgente");

    private final String label;

    TaskPriority(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
