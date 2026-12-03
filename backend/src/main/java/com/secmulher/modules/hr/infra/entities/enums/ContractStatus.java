package com.secmulher.modules.hr.infra.entities.enums;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

// Situação do contrato de estágio, calculada pelas datas (não fica gravada no banco)
public enum ContractStatus {
    UPCOMING("A iniciar"),
    ACTIVE("Vigente"),
    EXPIRING("Vencendo"),
    EXPIRED("Vencido"),
    TERMINATED("Encerrado");

    // Contrato vigente que termina em até 30 dias aparece como "vencendo"
    public static final int EXPIRING_DAYS = 30;

    private final String label;

    ContractStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    // Desligamento com data futura só vale a partir daquele dia
    public static ContractStatus of(LocalDate start, LocalDate end, LocalDate terminatedOn, LocalDate today) {
        if (terminatedOn != null && !terminatedOn.isAfter(today)) {
            return TERMINATED;
        }
        if (start.isAfter(today)) {
            return UPCOMING;
        }
        if (end.isBefore(today)) {
            return EXPIRED;
        }
        return ChronoUnit.DAYS.between(today, end) <= EXPIRING_DAYS ? EXPIRING : ACTIVE;
    }
}
