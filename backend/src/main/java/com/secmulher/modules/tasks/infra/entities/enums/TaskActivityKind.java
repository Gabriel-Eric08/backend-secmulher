package com.secmulher.modules.tasks.infra.entities.enums;

// Tipo de cada registro do histórico de atividades (de uma meta ou de uma tarefa)
public enum TaskActivityKind {
    CREATED("Cadastro"),
    FIELD_UPDATE("Alteração de campos"),
    NOTE("Anotação"),
    STARTED("Início"),
    PENDENCY_OPENED("Pendência aberta"),
    PENDENCY_RESOLVED("Pendência resolvida"),
    PUT_ON_HOLD("Pausa"),
    RESUMED("Retomada"),
    COMPLETED("Conclusão"),
    REOPENED("Reabertura"),
    CANCELLED("Cancelamento");

    private final String label;

    TaskActivityKind(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
