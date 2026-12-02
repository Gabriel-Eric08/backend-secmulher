package com.secmulher.modules.tasks.controllers;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ActivityResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.CompleteRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalDetailResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalFilter;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.GoalSort;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.NoteRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ReasonRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ResumeRequest;
import com.secmulher.modules.tasks.domain.services.TaskGoalService;
import com.secmulher.modules.tasks.infra.entities.enums.TaskGoalStatus;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/tasks/goals")
public class TaskGoalController {
    final TaskGoalService goalService;

    public TaskGoalController(TaskGoalService goalService) {
        this.goalService = goalService;
    }

    // ---------------------------------------------------------------- consultas

    // Filtros opcionais, combinados com "e". status aceita vários (?status=ACTIVE&status=ON_HOLD)
    @GetMapping
    public List<GoalResponse> search(
            @RequestParam(required = false) List<TaskGoalStatus> status,
            @RequestParam(required = false) Boolean open,
            @RequestParam(required = false) UUID ownerUserId,
            @RequestParam(required = false) Boolean mine,
            @RequestParam(required = false) Integer idleDays,
            @RequestParam(required = false) Integer dueWithinDays,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) GoalSort sort) {
        return goalService.search(new GoalFilter(status, open, ownerUserId, mine, idleDays, dueWithinDays, overdue, q),
            sort);
    }

    // Meta com as tarefas (na ordem definida), cada uma com as subtarefas
    @GetMapping("/{id}")
    public GoalDetailResponse findById(@PathVariable UUID id) {
        return goalService.findById(id);
    }

    @GetMapping("/{id}/timeline")
    public List<ActivityResponse> timeline(@PathVariable UUID id) {
        return goalService.timeline(id);
    }

    // ---------------------------------------------------------------- cadastro

    @PostMapping
    public ResponseEntity<GoalResponse> create(@RequestBody @Valid GoalRequest request) {
        GoalResponse created = goalService.create(request);
        return ResponseEntity.created(URI.create("/tasks/goals/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public GoalResponse update(@PathVariable UUID id, @RequestBody @Valid GoalRequest request) {
        return goalService.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        goalService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // ---------------------------------------------------------------- acompanhamento

    @PostMapping("/{id}/notes")
    public GoalResponse addNote(@PathVariable UUID id, @RequestBody @Valid NoteRequest request) {
        return goalService.addNote(id, request);
    }

    @PostMapping("/{id}/hold")
    public GoalResponse hold(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request) {
        return goalService.hold(id, request);
    }

    @PostMapping("/{id}/resume")
    public GoalResponse resume(@PathVariable UUID id, @RequestBody(required = false) @Valid ResumeRequest request) {
        return goalService.resume(id, request != null ? request : new ResumeRequest(null));
    }

    @PostMapping("/{id}/complete")
    public GoalResponse complete(@PathVariable UUID id, @RequestBody(required = false) @Valid CompleteRequest request) {
        return goalService.complete(id, request != null ? request : new CompleteRequest(null, null));
    }

    @PostMapping("/{id}/cancel")
    public GoalResponse cancel(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request) {
        return goalService.cancel(id, request);
    }

    @PostMapping("/{id}/reopen")
    public GoalResponse reopen(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request) {
        return goalService.reopen(id, request);
    }
}
