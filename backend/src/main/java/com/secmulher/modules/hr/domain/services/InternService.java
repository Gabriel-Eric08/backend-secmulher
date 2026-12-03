package com.secmulher.modules.hr.domain.services;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.secmulher.modules.core.domain.exceptions.ConflictException;
import com.secmulher.modules.core.domain.exceptions.FieldValidationException;
import com.secmulher.modules.core.domain.exceptions.NotFoundException;
import com.secmulher.modules.core.infra.entities.User;
import com.secmulher.modules.hr.domain.access.HrAccessService;
import com.secmulher.modules.hr.domain.dtos.InternDtos.InternRequest;
import com.secmulher.modules.hr.domain.dtos.InternDtos.InternResponse;
import com.secmulher.modules.hr.infra.entities.Intern;
import com.secmulher.modules.hr.infra.entities.enums.ContractStatus;
import com.secmulher.modules.hr.infra.repositories.InternRepository;

// Cadastro de estagiários e da vigência dos contratos. CPF único, só dígitos e com dígitos verificadores válidos
@Service
public class InternService {
    final InternRepository internRepository;
    final HrAccessService access;

    public InternService(InternRepository internRepository, HrAccessService access) {
        this.internRepository = internRepository;
        this.access = access;
    }

    Intern getInternById(UUID id) {
        return internRepository.findById(id)
            .orElseThrow(() -> new NotFoundException("Estagiário não encontrado: " + id));
    }

    @Transactional(readOnly = true)
    public List<InternResponse> findAll() {
        access.requireRead();
        LocalDate today = LocalDate.now();
        return internRepository.findAllByOrderByNameAsc().stream().map(i -> toResponse(i, today)).toList();
    }

    @Transactional(readOnly = true)
    public InternResponse findById(UUID id) {
        access.requireRead();
        return toResponse(getInternById(id), LocalDate.now());
    }

    @Transactional
    public InternResponse create(InternRequest request) {
        User createdBy = access.requireCreate();
        validate(request);
        if (internRepository.existsByCpf(request.cpf())) {
            throw new ConflictException("Já existe um estagiário com o CPF " + request.cpf());
        }
        Intern intern = Intern.builder().createdBy(createdBy).build();
        apply(intern, request);
        return toResponse(internRepository.saveAndFlush(intern), LocalDate.now());
    }

    @Transactional
    public InternResponse update(UUID id, InternRequest request) {
        access.requireUpdate();
        Intern intern = getInternById(id);
        validate(request);
        if (internRepository.existsByCpfAndIdNot(request.cpf(), id)) {
            throw new ConflictException("Já existe um estagiário com o CPF " + request.cpf());
        }
        apply(intern, request);
        return toResponse(internRepository.saveAndFlush(intern), LocalDate.now());
    }

    @Transactional
    public void delete(UUID id) {
        access.requireDelete();
        internRepository.delete(getInternById(id));
    }

    private void validate(InternRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (!validCpf(request.cpf())) {
            errors.put("cpf", "CPF inválido");
        }
        if (request.contractEnd().isBefore(request.contractStart())) {
            errors.put("contractEnd", "O fim da vigência não pode ser antes do início");
        }
        if (request.terminatedOn() != null && request.terminatedOn().isBefore(request.contractStart())) {
            errors.put("terminatedOn", "O desligamento não pode ser antes do início da vigência");
        }
        if (request.terminatedOn() == null && normalize(request.terminationReason()) != null) {
            errors.put("terminatedOn", "Informe a data do desligamento");
        }
        if (request.birthDate() != null && request.birthDate().isAfter(LocalDate.now())) {
            errors.put("birthDate", "A data de nascimento não pode estar no futuro");
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException("Dados do estagiário inválidos", errors);
        }
    }

    // Dígitos verificadores do CPF; rejeita sequências de um dígito só (000..., 111...)
    static boolean validCpf(String cpf) {
        if (cpf == null || !cpf.matches("\\d{11}") || cpf.chars().distinct().count() == 1) {
            return false;
        }
        for (int len = 9; len <= 10; len++) {
            int sum = 0;
            for (int i = 0; i < len; i++) {
                sum += Character.getNumericValue(cpf.charAt(i)) * (len + 1 - i);
            }
            int digit = (sum * 10) % 11 % 10;
            if (digit != Character.getNumericValue(cpf.charAt(len))) {
                return false;
            }
        }
        return true;
    }

    private void apply(Intern intern, InternRequest request) {
        intern.setName(request.name().trim());
        intern.setCpf(request.cpf());
        intern.setBirthDate(request.birthDate());
        intern.setEmail(normalize(request.email()));
        intern.setPhone(normalize(request.phone()));
        intern.setInstitution(request.institution().trim());
        intern.setCourse(request.course().trim());
        intern.setCoursePeriod(normalize(request.coursePeriod()));
        intern.setIntegrationAgency(normalize(request.integrationAgency()));
        intern.setDepartment(normalize(request.department()));
        intern.setSupervisorName(normalize(request.supervisorName()));
        intern.setWeeklyHours(request.weeklyHours());
        intern.setStipend(request.stipend());
        intern.setContractStart(request.contractStart());
        intern.setContractEnd(request.contractEnd());
        intern.setTerminatedOn(request.terminatedOn());
        intern.setTerminationReason(request.terminatedOn() != null ? normalize(request.terminationReason()) : null);
        intern.setNotes(normalize(request.notes()));
    }

    static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static InternResponse toResponse(Intern i, LocalDate today) {
        ContractStatus status = ContractStatus.of(i.getContractStart(), i.getContractEnd(), i.getTerminatedOn(), today);
        Long daysRemaining = status == ContractStatus.TERMINATED ? null : ChronoUnit.DAYS.between(today, i.getContractEnd());
        return new InternResponse(
            i.getId(),
            i.getName(),
            i.getCpf(),
            i.getBirthDate(),
            i.getEmail(),
            i.getPhone(),
            i.getInstitution(),
            i.getCourse(),
            i.getCoursePeriod(),
            i.getIntegrationAgency(),
            i.getDepartment(),
            i.getSupervisorName(),
            i.getWeeklyHours(),
            i.getStipend(),
            i.getContractStart(),
            i.getContractEnd(),
            i.getTerminatedOn(),
            i.getTerminationReason(),
            status.name(),
            status.getLabel(),
            daysRemaining,
            i.getNotes(),
            i.getCreatedBy() != null ? i.getCreatedBy().getId() : null,
            i.getCreatedAt(),
            i.getUpdatedAt());
    }
}
