package com.secmulher.modules.hr.domain.dtos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class InternDtos {
    private InternDtos() {}

    // terminatedOn + terminationReason: desligamento antes do fim da vigência (nulos = contrato segue)
    public record InternRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Pattern(regexp = "\\d{11}", message = "deve ter 11 dígitos") String cpf,
        LocalDate birthDate,
        @Email @Size(max = 255) String email,
        @Size(max = 50) String phone,
        @NotBlank @Size(max = 255) String institution,
        @NotBlank @Size(max = 255) String course,
        @Size(max = 50) String coursePeriod,
        @Size(max = 255) String integrationAgency,
        @Size(max = 255) String department,
        @Size(max = 255) String supervisorName,
        @Min(1) @Max(40) Integer weeklyHours,
        @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal stipend,
        @NotNull LocalDate contractStart,
        @NotNull LocalDate contractEnd,
        LocalDate terminatedOn,
        @Size(max = 2000) String terminationReason,
        @Size(max = 2000) String notes
    ) {}

    // contractStatus: UPCOMING, ACTIVE, EXPIRING (até 30 dias para o fim), EXPIRED ou TERMINATED.
    // daysRemaining: dias até o fim da vigência (negativo = vencido; nulo quando encerrado)
    public record InternResponse(
        UUID id,
        String name,
        String cpf,
        LocalDate birthDate,
        String email,
        String phone,
        String institution,
        String course,
        String coursePeriod,
        String integrationAgency,
        String department,
        String supervisorName,
        Integer weeklyHours,
        BigDecimal stipend,
        LocalDate contractStart,
        LocalDate contractEnd,
        LocalDate terminatedOn,
        String terminationReason,
        String contractStatus,
        String contractStatusLabel,
        Long daysRemaining,
        String notes,
        UUID createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
    ) {}
}
