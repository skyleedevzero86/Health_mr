package com.sleekydz86.support.schedule.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.schedule.dto.ScheduleRequest;
import com.sleekydz86.support.schedule.dto.ScheduleResponse;
import com.sleekydz86.support.schedule.service.MyScheduleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Tag(name = "내 일정")
@RestController
@RequestMapping("/api/my-schedules")
@RequiredArgsConstructor
public class MyScheduleController {

    private final MyScheduleService service;

    @Operation(summary = "내 일정 조회",
            description = "본인 일정만 보인다")
    @GetMapping
    @AuthRole({"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<List<ScheduleResponse>> findMine(
            @AuthUser Long userId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.findMine(userId, from, to));
    }

    @Operation(summary = "내 일정 등록",
            description = "일정을 등록해도 근태 상태는 바뀌지 않는다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<ScheduleResponse> create(@AuthUser Long userId, @RequestBody ScheduleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(userId, request));
    }

    @Operation(summary = "내 일정 수정")
    @PutMapping("/{scheduleId}")
    @AuthRole({"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<ScheduleResponse> update(@AuthUser Long userId, @PathVariable Long scheduleId,
                                                   @RequestBody ScheduleRequest request) {
        return ResponseEntity.ok(service.update(userId, scheduleId, request));
    }

    @Operation(summary = "내 일정 취소")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @PostMapping("/{scheduleId}/cancel")
    @AuthRole({"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> cancel(@AuthUser Long userId, @PathVariable Long scheduleId) {
        service.cancel(userId, scheduleId);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, String>> invalidInput() {
        return ResponseEntity.badRequest().body(Map.of("message", "일정 구분과 날짜를 다시 확인해 주세요."));
    }
}
