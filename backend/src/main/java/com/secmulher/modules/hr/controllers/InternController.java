package com.secmulher.modules.hr.controllers;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.secmulher.modules.hr.domain.dtos.InternDtos.InternRequest;
import com.secmulher.modules.hr.domain.dtos.InternDtos.InternResponse;
import com.secmulher.modules.hr.domain.services.InternService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/hr/interns")
public class InternController {
    final InternService internService;

    public InternController(InternService internService) {
        this.internService = internService;
    }

    @GetMapping
    public List<InternResponse> findAll() {
        return internService.findAll();
    }

    @GetMapping("/{id}")
    public InternResponse findById(@PathVariable UUID id) {
        return internService.findById(id);
    }

    @PostMapping
    public ResponseEntity<InternResponse> create(@RequestBody @Valid InternRequest request) {
        InternResponse created = internService.create(request);
        return ResponseEntity.created(URI.create("/hr/interns/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public InternResponse update(@PathVariable UUID id, @RequestBody @Valid InternRequest request) {
        return internService.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        internService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
