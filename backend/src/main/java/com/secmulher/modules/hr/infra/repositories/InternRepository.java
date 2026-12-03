package com.secmulher.modules.hr.infra.repositories;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.secmulher.modules.hr.infra.entities.Intern;

public interface InternRepository extends JpaRepository<Intern, UUID> {

    List<Intern> findAllByOrderByNameAsc();

    boolean existsByCpf(String cpf);

    boolean existsByCpfAndIdNot(String cpf, UUID id);
}
