package com.secmulher.modules.tasks.infra.entities.enums;

// Tipo da pendência de uma tarefa
public enum TaskPendencyKind {
    IMPEDIMENT("Impedimento"),
    WAITING("Aguardando");

    private final String label;

    TaskPendencyKind(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
