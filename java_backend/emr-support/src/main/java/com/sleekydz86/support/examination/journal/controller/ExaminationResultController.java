package com.sleekydz86.support.examination.journal.controller;

import jakarta.validation.Valid;
import com.sleekydz86.support.examination.journal.dto.ExaminationUnconfirmRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.RequestParam;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultRegisterRequest;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultResponse;
import com.sleekydz86.support.examination.journal.dto.ExaminationResultUpdateRequest;
import com.sleekydz86.support.examination.journal.service.ExaminationResultService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Tag(name = "검사 결과")
@RestController
@RequestMapping("/api/examination/result")
@RequiredArgsConstructor
public class ExaminationResultController {

    private final ExaminationResultService resultService;

    @Operation(summary = "검사 결과 등록",
            description = "환자가 진료의 환자와 다르면 400 으로 거절하고 저장하지 않는다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole({ "DOCTOR", "NURSE", "ADMIN" })
    public ResponseEntity<Map<String, Object>> registerResult(@AuthUser Long actorId, @RequestBody ExaminationResultRegisterRequest request) {
        try {
            ExaminationResultResponse response = resultService.registerResult(actorId, request);
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                    "message", "검사 결과가 등록되었습니다.",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 결과 등록 실패",
                    "error", e.getMessage()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "검사 결과 등록 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 결과 상세 조회")
    @GetMapping("/{resultId}")
    @AuthRole({ "DOCTOR", "NURSE", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getResult(
            @AuthUser Long userId,
            @PathVariable Long resultId,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            ExaminationResultResponse response = resultService.readResult(userId, resultId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 결과 조회 성공",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                    "message", "검사 결과 조회 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "환자의 검사 결과 조회")
    @GetMapping("/patient/{patientNo}")
    @AuthRole({ "DOCTOR", "NURSE", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getResultsByPatient(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationResultResponse> responses = resultService.readResultsByPatient(userId, patientNo, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "환자별 검사 결과 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "환자별 검사 결과 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 항목의 결과 조회")
    @GetMapping("/examination/{examinationId}")
    @AuthRole({ "DOCTOR", "NURSE", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getResultsByExamination(
            @AuthUser Long userId,
            @PathVariable Long examinationId,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationResultResponse> responses = resultService.readResultsByExamination(userId, examinationId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사별 검사 결과 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "검사별 검사 결과 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "날짜별 검사 결과 조회")
    @GetMapping("/date/{date}")
    @AuthRole({ "DOCTOR", "NURSE", "MEDICAL_RECORDS", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getResultsByDate(
            @AuthUser Long userId,
            @PathVariable LocalDate date,
            @RequestParam(value = "reason", required = false) String reason) {
        try {
            List<ExaminationResultResponse> responses = resultService.readResultsByDate(userId, date, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "날짜별 검사 결과 조회 성공",
                    "data", responses
            ));
        } catch (BaseException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                    "message", "날짜별 검사 결과 조회 중 오류가 발생했습니다.",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 결과 수정")
    @PutMapping("/{resultId}")
    @AuthRole({ "DOCTOR", "NURSE", "ADMIN" })
    public ResponseEntity<Map<String, Object>> updateResult(
            @AuthUser Long actorId,
            @PathVariable Long resultId,
            @RequestBody ExaminationResultUpdateRequest request) {
        try {
            ExaminationResultResponse response = resultService.updateResult(actorId, resultId, request);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 결과가 수정되었습니다.",
                    "data", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 결과 수정 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 결과 삭제")
    @DeleteMapping("/{resultId}")
    @AuthRole({ "ADMIN" })
    public ResponseEntity<Map<String, Object>> deleteResult(@AuthUser Long actorId, @PathVariable Long resultId, @RequestParam(required = false) String reason) {
        try {
            ExaminationResultResponse response = resultService.deleteResult(actorId, resultId, reason);
            return ResponseEntity.ok(Map.of(
                    "message", "검사 결과가 삭제되었습니다.",
                    "deletedResult", response
            ));
        } catch (BaseException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "검사 결과 삭제 실패",
                    "error", e.getMessage()
            ));
        }
    }

    @Operation(summary = "검사 결과 확정",
            description = "의사만 확정한다. 확정할 때의 단위와 참고치를 함께 남긴다. 확정한 결과는 고치거나 지울 수 없고 검사결과지에는 확정한 결과만 들어간다")
    @PostMapping("/{resultId}/confirm")
    @AuthRole({ "DOCTOR" })
    public ResponseEntity<ExaminationResultResponse> confirm(@AuthUser Long userId, @PathVariable("resultId") Long resultId) {
        return ResponseEntity.ok(resultService.confirm(userId, resultId));
    }

    @Operation(summary = "검사 결과 확정 풀기",
            description = "의사가 까닭을 적고 푼다. 이미 발급한 그 진료의 검사결과지는 함께 취소된다")
    @PostMapping("/{resultId}/unconfirm")
    @AuthRole({ "DOCTOR" })
    public ResponseEntity<ExaminationResultResponse> unconfirm(@AuthUser Long userId, @PathVariable("resultId") Long resultId,
                                                               @Valid @RequestBody ExaminationUnconfirmRequest request) {
        return ResponseEntity.ok(resultService.unconfirm(userId, resultId, request.reason()));
    }
}
