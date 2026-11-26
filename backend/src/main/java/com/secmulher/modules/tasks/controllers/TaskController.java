package com.secmulher.modules.tasks.controllers;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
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

import com.secmulher.modules.tasks.domain.dtos.TaskDtos.AccessResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ActivityResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.CompleteRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.NoteRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.PendencyRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.PendencyResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ReasonRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ResolvePendencyRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.ResumeRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.StartRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskFilter;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskLevel;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskOptionsResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskRequest;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskResponse;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskSort;
import com.secmulher.modules.tasks.domain.dtos.TaskDtos.TaskSummaryResponse;
import com.secmulher.modules.tasks.domain.services.TaskService;
import com.secmulher.modules.tasks.domain.services.TaskTrackingService;
import com.secmulher.modules.tasks.infra.entities.enums.TaskPendencyKind;
import com.secmulher.modules.tasks.infra.entities.enums.TaskPriority;
import com.secmulher.modules.tasks.infra.entities.enums.TaskStatus;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/tasks")
public class TaskController {
    final TaskService taskService;
    final TaskTrackingService trackingService;

    public TaskController(TaskService taskService, TaskTrackingService trackingService) {
        this.taskService = taskService;
        this.trackingService = trackingService;
    }

    // ---------------------------------------------------------------- consultas

    // Filtros opcionais, combinados com "e". status e priority aceitam vários (?status=WAITING&status=BLOCKED)
    @GetMapping
    public List<TaskResponse> search(
            @RequestParam(required = false) UUID goalId,
            @RequestParam(required = false) UUID parentId,
            @RequestParam(required = false) TaskLevel level,
            @RequestParam(required = false) List<TaskStatus> status,
            @RequestParam(required = false) Boolean open,
            @RequestParam(required = false) Boolean pending,
            @RequestParam(required = false) TaskPendencyKind pendencyKind,
            @RequestParam(required = false) List<TaskPriority> priority,
            @RequestParam(required = false) UUID responsibleUserId,
            @RequestParam(required = false) String responsibleName,
            @RequestParam(required = false) Boolean mine,
            @RequestParam(required = false) Integer idleDays,
            @RequestParam(required = false) Integer dueWithinDays,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) TaskSort sort) {
        TaskFilter filter = new TaskFilter(goalId, parentId, level, status, open, pending, pendencyKind, priority,
            responsibleUserId, responsibleName, mine, idleDays, dueWithinDays, overdue, q);
        return taskService.search(filter, sort);
    }

    // Contadores para o painel (tarefas e subtarefas)
    @GetMapping("/summary")
    public TaskSummaryResponse summary(
            @RequestParam(required = false) UUID goalId,
            @RequestParam(required = false) UUID responsibleUserId,
            @RequestParam(required = false) String responsibleName,
            @RequestParam(required = false) Boolean mine) {
        return taskService.summary(goalId, responsibleUserId, responsibleName, mine);
    }

    // Valores já usados (metas, responsáveis, donos), para montar os filtros. goalId limita os responsáveis
    @GetMapping("/options")
    public TaskOptionsResponse options(@RequestParam(required = false) UUID goalId) {
        return taskService.options(goalId);
    }

    // Permissões do usuário logado na categoria do módulo
    @GetMapping("/access")
    public AccessResponse access() {
        return taskService.myAccess();
    }

    // Tarefa com as subtarefas
    @GetMapping("/{id}")
    public TaskResponse findById(@PathVariable UUID id) {
        return taskService.findById(id);
    }

    @GetMapping("/{id}/timeline")
    public List<ActivityResponse> timeline(@PathVariable UUID id) {
        return trackingService.timeline(id);
    }

    @GetMapping("/{id}/pendencies")
    public List<PendencyResponse> pendencies(@PathVariable UUID id, @RequestParam(required = false) Boolean open) {
        return trackingService.pendencies(id, open);
    }

    // ---------------------------------------------------------------- cadastro

    // Com parentId cria uma subtarefa
    @PostMapping
    public ResponseEntity<TaskResponse> create(@RequestBody @Valid TaskRequest request) {
        TaskResponse created = taskService.create(request);
        return ResponseEntity.created(URI.create("/tasks/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public TaskResponse update(@PathVariable UUID id, @RequestBody @Valid TaskRequest request) {
        return taskService.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        taskService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // ---------------------------------------------------------------- acompanhamento

    @PostMapping("/{id}/notes")
    public TaskResponse addNote(@PathVariable UUID id, @RequestBody @Valid NoteRequest request) {
        return trackingService.addNote(id, request);
    }

    @PostMapping("/{id}/start")
    public TaskResponse start(@PathVariable UUID id, @RequestBody(required = false) @Valid StartRequest request) {
        return trackingService.start(id, request != null ? request : new StartRequest(null, null));
    }

    @PostMapping("/{id}/pendencies")
    public ResponseEntity<PendencyResponse> openPendency(@PathVariable UUID id,
            @RequestBody @Valid PendencyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(trackingService.openPendency(id, request));
    }

    @PostMapping("/{id}/pendencies/{pendencyId}/resolve")
    public PendencyResponse resolvePendency(@PathVariable UUID id, @PathVariable UUID pendencyId,
            @RequestBody @Valid ResolvePendencyRequest request) {
        return trackingService.resolvePendency(id, pendencyId, request);
    }

    @PostMapping("/{id}/hold")
    public TaskResponse hold(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request) {
        return trackingService.hold(id, request);
    }

    @PostMapping("/{id}/resume")
    public TaskResponse resume(@PathVariable UUID id, @RequestBody(required = false) @Valid ResumeRequest request) {
        return trackingService.resume(id, request != null ? request : new ResumeRequest(null));
    }

    @PostMapping("/{id}/complete")
    public TaskResponse complete(@PathVariable UUID id, @RequestBody(required = false) @Valid CompleteRequest request) {
        return trackingService.complete(id, request != null ? request : new CompleteRequest(null, null));
    }

    @PostMapping("/{id}/cancel")
    public TaskResponse cancel(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request) {
        return trackingService.cancel(id, request);
    }

    @PostMapping("/{id}/reopen")
    public TaskResponse reopen(@PathVariable UUID id, @RequestBody @Valid ReasonRequest request) {
        return trackingService.reopen(id, request);
    }
}
