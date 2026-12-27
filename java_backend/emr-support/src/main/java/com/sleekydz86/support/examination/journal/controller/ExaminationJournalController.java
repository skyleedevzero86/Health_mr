package com.sleekydz86.support.examination.journal.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.RequestParam;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.support.examination.journal.dto.ExaminationJournalRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationJournalResponse;
import com.sleekydz86.support.examination.journal.dto.ExaminationJournalUpdateRequest;
import com.sleekydz86.support.examination.journal.service.ExaminationJournalService;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.BaseException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@Tag(name = "검사 일지")
@RestController
@RequestMapping("/api/examination/journal")
@RequiredArgsConstructor
public class ExaminationJournalController {

    private final ExaminationJournalService journalService;

    @Operation(summary = "검사 일지 등록",
            description = "환자가 진료의 환자와 다르면 400 으로 거절하고 저장하지 않는다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole(roles = {"DOCTOR", "NURSE"})
    public ResponseEntity<Map<String, Object>> registerJournal(@RequestBody ExaminationJournalRegisterRequest request) {
        try {
            ExaminationJournalResponse response = journalService.registerJournal(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                    "message", "검사 일지가 등록되었습니다.",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 일지 등록 실패",
                    "error", e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "검사 일지 등록 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 일지 상세 조회")
    @GetMapping("/{journalId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getJournal(
            @AuthUser Long userId,
            @PathVariable Long journalId,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            ExaminationJournalResponse response = journalService.readJournal(userId, journalId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 일지 조회 성공",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                    "message", "검사 일지 조회 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "환자의 검사 일지 조회")
    @GetMapping("/patient/{patientNo}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getJournalsByPatient(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationJournalResponse> responses = journalService.readJournalsByPatient(userId, patientNo, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "환자별 검사 일지 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "환자별 검사 일지 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 항목의 검사 일지 조회")
    @GetMapping("/examination/{examinationId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getJournalsByExamination(
            @AuthUser Long userId,
            @PathVariable Long examinationId,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationJournalResponse> responses = journalService.readJournalsByExamination(userId, examinationId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사별 검사 일지 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "검사별 검사 일지 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "진료의 검사 일지 조회")
    @GetMapping("/treatment/{treatmentId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<Map<String, Object>> getJournalsByTreatment(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationJournalResponse> responses = journalService.readJournalsByTreatment(userId, treatmentId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "진료별 검사 일지 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "진료별 검사 일지 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 일지 수정")
    @PutMapping("/{journalId}")
    @AuthRole(roles = {"DOCTOR", "NURSE"})
    public ResponseEntity<Map<String, Object>> updateJournal(
            @PathVariable Long journalId,
            @RequestBody ExaminationJournalUpdateRequest request) {
        try {
            ExaminationJournalResponse response = journalService.updateJournal(journalId, request);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 일지가 수정되었습니다.",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 일지 수정 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 일지 삭제")
    @DeleteMapping("/{journalId}")
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<Map<String, Object>> deleteJournal(@AuthUser Long actorId, @PathVariable Long journalId, @RequestParam(required = false) String reason) {
        try {
            ExaminationJournalResponse response = journalService.deleteJournal(actorId, journalId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 일지가 삭제되었습니다.",
                    "deletedJournal", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 일지 삭제 실패",
                    "error", e.getMessage()
            ));
        }
    }
}

