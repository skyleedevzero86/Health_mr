package com.sleekydz86.support.task.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.task.dto.TaskDtos.ChangeRequest;
import com.sleekydz86.support.task.dto.TaskDtos.CreateRequest;
import com.sleekydz86.support.task.dto.TaskDtos.TaskDetailResponse;
import com.sleekydz86.support.task.dto.TaskDtos.TaskResponse;
import com.sleekydz86.support.task.dto.TaskDtos.TaskSummaryResponse;
import com.sleekydz86.support.task.service.WorkTaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "업무")
@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class WorkTaskController {

    private final WorkTaskService taskService;

    @Operation(summary = "업무 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<TaskResponse> create(@AuthUser Long userId, @RequestBody CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(taskService.create(userId, request));
    }

    @Operation(summary = "업무 목록 조회")
    @GetMapping
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public Page<TaskResponse> list(@AuthUser Long userId,
                                   @RequestParam(defaultValue = "OPEN") WorkTaskService.Scope scope,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(required = false) String priority,
                                   @RequestParam(required = false) String type,
                                   @RequestParam(defaultValue = "false") boolean overdue,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "20") int size) {
        return taskService.list(userId, scope, status, priority, type, overdue, page, size);
    }

    @Operation(summary = "업무 요약 조회")
    @GetMapping("/summary")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskSummaryResponse summary(@AuthUser Long userId) {
        return taskService.summary(userId);
    }

    @Operation(summary = "업무 상세 조회")
    @GetMapping("/{taskId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskDetailResponse get(@AuthUser Long userId, @PathVariable Long taskId) {
        return taskService.get(userId, taskId);
    }

    @Operation(summary = "업무 담당자 지정")
    @PostMapping("/{taskId}/assign")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskResponse assign(@AuthUser Long userId, @PathVariable Long taskId, @RequestBody ChangeRequest request) {
        return taskService.assign(userId, taskId, request);
    }

    @Operation(summary = "업무 넘기기")
    @PostMapping("/{taskId}/handover")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskResponse handover(@AuthUser Long userId, @PathVariable Long taskId, @RequestBody ChangeRequest request) {
        return taskService.handover(userId, taskId, request);
    }

    @Operation(summary = "업무 담당자 해제")
    @PostMapping("/{taskId}/unassign")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskResponse unassign(@AuthUser Long userId, @PathVariable Long taskId, @RequestBody ChangeRequest request) {
        return taskService.unassign(userId, taskId, request);
    }

    @Operation(summary = "업무 시작")
    @PostMapping("/{taskId}/start")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskResponse start(@AuthUser Long userId, @PathVariable Long taskId, @RequestBody ChangeRequest request) {
        return taskService.start(userId, taskId, request);
    }

    @Operation(summary = "업무 보류")
    @PostMapping("/{taskId}/hold")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskResponse hold(@AuthUser Long userId, @PathVariable Long taskId, @RequestBody ChangeRequest request) {
        return taskService.hold(userId, taskId, request);
    }

    @Operation(summary = "업무 다시 시작")
    @PostMapping("/{taskId}/resume")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskResponse resume(@AuthUser Long userId, @PathVariable Long taskId, @RequestBody ChangeRequest request) {
        return taskService.resume(userId, taskId, request);
    }

    @Operation(summary = "업무 완료")
    @PostMapping("/{taskId}/complete")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskResponse complete(@AuthUser Long userId, @PathVariable Long taskId, @RequestBody ChangeRequest request) {
        return taskService.complete(userId, taskId, request);
    }

    @Operation(summary = "업무 중요도 변경")
    @PostMapping("/{taskId}/priority")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public TaskResponse priority(@AuthUser Long userId, @PathVariable Long taskId, @RequestBody ChangeRequest request) {
        return taskService.changePriority(userId, taskId, request);
    }
}
