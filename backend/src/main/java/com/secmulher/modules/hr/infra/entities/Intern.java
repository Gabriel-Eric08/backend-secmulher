package com.secmulher.modules.hr.infra.entities;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.secmulher.modules.core.infra.entities.User;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

// Estagiário e a vigência do contrato (termo de compromisso de estágio)
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Table(name = "hr_interns")
@Entity
public class Intern {

    @Id
    @GeneratedValue(strategy = jakarta.persistence.GenerationType.UUID)
    private UUID id;

    @Column(name = "name", nullable = false)
    private String name;

    // Só dígitos
    @Column(name = "cpf", nullable = false, length = 11)
    private String cpf;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Column(name = "email")
    private String email;

    @Column(name = "phone", length = 50)
    private String phone;

    @Column(name = "institution", nullable = false)
    private String institution;

    @Column(name = "course", nullable = false)
    private String course;

    @Column(name = "course_period", length = 50)
    private String coursePeriod;

    @Column(name = "integration_agency")
    private String integrationAgency;

    @Column(name = "department")
    private String department;

    @Column(name = "supervisor_name")
    private String supervisorName;

    @Column(name = "weekly_hours")
    private Integer weeklyHours;

    @Column(name = "stipend", precision = 12, scale = 2)
    private BigDecimal stipend;

    @Column(name = "contract_start", nullable = false)
    private LocalDate contractStart;

    @Column(name = "contract_end", nullable = false)
    private LocalDate contractEnd;

    // Desligamento antes do fim da vigência
    @Column(name = "terminated_on")
    private LocalDate terminatedOn;

    @Column(name = "termination_reason", columnDefinition = "text")
    private String terminationReason;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
