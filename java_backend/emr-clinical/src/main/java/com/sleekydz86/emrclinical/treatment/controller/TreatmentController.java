package com.sleekydz86.emrclinical.treatment.controller;

import com.sleekydz86.emrclinical.treatment.dto.TreatmentWaitingResponse;
import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCompleteRequest;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentDetailResponse;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentResponse;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentUpdateRequest;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.treatment.statistics.TreatmentStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.statistics.TreatmentStatisticsService;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "진료")
@RestController
@RequestMapping("/api/treatment")
@RequiredArgsConstructor
public class TreatmentController {

    private final TreatmentService treatmentService;
    private final TreatmentStatisticsService treatmentStatisticsService;
    private final ExcelExportService excelExportService;

    @Operation(summary = "진료 등록",
            description = "휴진 중인 의사에게는 등록할 수 없다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ResponseEntity<TreatmentResponse> createTreatment(
            @Valid @RequestBody TreatmentCreateRequest request) {
        TreatmentEntity treatment = treatmentService.createTreatment(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(TreatmentResponse.from(treatment));
    }

    @Operation(summary = "진료 상세 조회", description = "의사 연락처와 이메일은 시스템 관리자가 아니면 일부를 가린다")
    @GetMapping("/{treatmentId}")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<TreatmentDetailResponse> getTreatmentDetail(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        TreatmentEntity treatment = treatmentService.readTreatmentById(userId, treatmentId, reason);
        return ResponseEntity.ok(TreatmentDetailResponse.from(treatment));
    }

    @Operation(summary = "진료 목록 조회")
    @GetMapping
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<Page<TreatmentResponse>> getAllTreatments(
            @AuthUser Long userId,
            
            @PageableDefault(size = 20, sort = "treatmentDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) Long doctorId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) TreatmentType treatmentType,
            @RequestParam(required = false) TreatmentStatus treatmentStatus,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            @RequestParam(value = "reason", required = false) String reason) {

        Page<TreatmentEntity> treatments;
        if (patientNo != null) {
            treatments = treatmentService.readTreatmentsByPatientNo(userId, patientNo, pageable, reason);
        } else if (doctorId != null) {
            treatments = treatmentService.readTreatmentsByDoctor(userId, doctorId, pageable, reason);
        } else if (treatmentType != null) {
            treatments = treatmentService.readTreatmentsByType(userId, treatmentType, pageable, reason);
        } else if (treatmentStatus != null) {
            treatments = treatmentService.readTreatmentsByStatus(userId, treatmentStatus, pageable, reason);
        } else {
            treatments = treatmentService.readAllTreatments(userId, pageable, reason);
        }

        return ResponseEntity.ok(treatments.map(TreatmentResponse::from));
    }

    @Operation(summary = "환자의 진료 목록 조회")
    @GetMapping("/patient/{patientNo}")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<Page<TreatmentResponse>> getTreatmentsByPatient(
            @AuthUser Long userId,
            
            @PathVariable Long patientNo,
            @PageableDefault(size = 20, sort = "treatmentDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<TreatmentEntity> treatments = treatmentService.readTreatmentsByPatientNo(userId, patientNo, pageable, reason);
        return ResponseEntity.ok(treatments.map(TreatmentResponse::from));
    }

    @Operation(summary = "의사의 진료 목록 조회")
    @GetMapping("/doctor/{doctorId}")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<Page<TreatmentResponse>> getTreatmentsByDoctor(
            @AuthUser Long userId,
            
            @PathVariable Long doctorId,
            @PageableDefault(size = 20, sort = "treatmentDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<TreatmentEntity> treatments = treatmentService.readTreatmentsByDoctor(userId, doctorId, pageable, reason);
        return ResponseEntity.ok(treatments.map(TreatmentResponse::from));
    }

    @Operation(summary = "종류별 진료 목록 조회")
    @GetMapping("/type/{type}")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<Page<TreatmentResponse>> getTreatmentsByType(
            @AuthUser Long userId,
            
            @PathVariable TreatmentType type,
            @PageableDefault(size = 20, sort = "treatmentDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<TreatmentEntity> treatments = treatmentService.readTreatmentsByType(userId, type, pageable, reason);
        return ResponseEntity.ok(treatments.map(TreatmentResponse::from));
    }

    @Operation(summary = "상태별 진료 목록 조회")
    @GetMapping("/status/{status}")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<Page<TreatmentResponse>> getTreatmentsByStatus(
            @AuthUser Long userId,
            
            @PathVariable TreatmentStatus status,
            @PageableDefault(size = 20, sort = "treatmentDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<TreatmentEntity> treatments = treatmentService.readTreatmentsByStatus(userId, status, pageable, reason);
        return ResponseEntity.ok(treatments.map(TreatmentResponse::from));
    }

    @Operation(summary = "기간별 진료 조회")
    @GetMapping("/date-range")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<List<TreatmentResponse>> getTreatmentsByDateRange(
            @AuthUser Long userId,
            
            @RequestParam LocalDate start,
            @RequestParam LocalDate end,
            @RequestParam(value = "reason", required = false) String reason) {
        List<TreatmentEntity> treatments = treatmentService.readTreatmentsByDateRange(userId, start, end, reason);
        return ResponseEntity.ok(treatments.stream().map(TreatmentResponse::from).toList());
    }

    @Operation(summary = "오늘 진료 조회")
    @GetMapping("/today")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<List<TreatmentResponse>> getTodayTreatments(
            @AuthUser Long userId,
            @RequestParam(value = "reason", required = false) String reason) {
        List<TreatmentEntity> treatments = treatmentService.readTodayTreatments(userId, reason);
        return ResponseEntity.ok(treatments.stream().map(TreatmentResponse::from).toList());
    }

    @Operation(summary = "진료 대기 현황 조회")
    @GetMapping("/waiting")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE" })
    public ResponseEntity<List<TreatmentWaitingResponse>> getWaitingBoard() {
        return ResponseEntity.ok(treatmentService.getWaitingBoard());
    }

    @Operation(summary = "환자 호출")
    @PostMapping("/{treatmentId}/call")
    @AuthRole({ "DOCTOR", "NURSE" })
    public ResponseEntity<Void> callPatient(
            @AuthUser Long userId,
            @PathVariable Long treatmentId) {
        treatmentService.callPatient(treatmentId, userId, treatmentService.isDoctor(userId));
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "접수의 진료 조회")
    @GetMapping("/checkin/{checkInId}")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<TreatmentResponse> getTreatmentByCheckIn(
            @AuthUser Long userId,
            @PathVariable Long checkInId,
            @RequestParam(value = "reason", required = false) String reason) {
        TreatmentEntity treatment = treatmentService.readTreatmentByCheckInId(userId, checkInId, reason);
        return ResponseEntity.ok(TreatmentResponse.from(treatment));
    }

    @Operation(summary = "진료 수정")
    @PutMapping("/{treatmentId}")
    @AuthRole({ "DOCTOR", "ADMIN" })
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<TreatmentResponse> updateTreatment(
            @PathVariable Long treatmentId,
            @Valid @RequestBody TreatmentUpdateRequest request) {
        TreatmentEntity treatment = treatmentService.updateTreatment(treatmentId, request);
        return ResponseEntity.ok(TreatmentResponse.from(treatment));
    }

    @Operation(summary = "진료 시작")
    @PostMapping("/{treatmentId}/start")
    @AuthRole({ "DOCTOR", "ADMIN" })
    public ResponseEntity<Void> startTreatment(@PathVariable Long treatmentId) {
        treatmentService.startTreatment(treatmentId);
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "진료 완료",
            description = "시작한 진료만 완료할 수 있다. 완료하면 수납이 만들어진다")
    @PostMapping("/{treatmentId}/complete")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN" })
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<Void> completeTreatment(
            @PathVariable Long treatmentId,
            @Valid @RequestBody TreatmentCompleteRequest request) {
        treatmentService.completeTreatment(treatmentId, request);
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "진료 취소")
    @PostMapping("/{treatmentId}/cancel")
    @AuthRole({ "DOCTOR", "ADMIN" })
    @AuditLog(action = AuditLog.ActionType.DELETE)
    public ResponseEntity<Void> cancelTreatment(
            @AuthUser Long actorId,
            @PathVariable Long treatmentId,
            @RequestParam(required = false) String cancelReason) {
        treatmentService.cancelTreatment(actorId, treatmentId, cancelReason);
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "일별 진료 통계 조회")
    @GetMapping("/statistics/daily")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<TreatmentStatisticsResponse> getDailyStatistics(@RequestParam LocalDate date) {
        return ResponseEntity.ok(treatmentStatisticsService.getDailyStatistics(date));
    }

    @Operation(summary = "기간별 진료 통계 조회")
    @GetMapping("/statistics/period")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<TreatmentStatisticsResponse> getPeriodStatistics(
            @RequestParam LocalDate startDate,
            @RequestParam LocalDate endDate) {
        return ResponseEntity.ok(treatmentStatisticsService.getPeriodStatistics(startDate, endDate));
    }

    @Operation(summary = "의사별 진료 통계 조회")
    @GetMapping("/statistics/doctor/{doctorId}")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<TreatmentStatisticsResponse> getDoctorStatistics(
            @PathVariable Long doctorId,
            @RequestParam LocalDate startDate,
            @RequestParam LocalDate endDate) {
        return ResponseEntity.ok(treatmentStatisticsService.getDoctorStatistics(doctorId, startDate, endDate));
    }

    @Operation(summary = "진료 목록 엑셀 내려받기",
            description = "의사와 간호사와 관리자만 받고 원무 직원은 받지 못한다. 고른 병원의 진료만 담고 누가 받았는지 조회 기록을 남긴다")
    @GetMapping("/export")
    @AuthRole({ "DOCTOR", "ADMIN", "NURSE" })
    public void exportTreatmentsToExcel(
            @AuthUser Long userId,
            @RequestParam(value = "reason", required = false) String reason,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) Long doctorId,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            HttpServletResponse response) throws IOException {

        List<TreatmentEntity> treatments = treatmentService.readTreatmentsForExport(
                userId, patientNo, doctorId, startDate, endDate, reason);

        List<String> headers = List.of(
                "진료ID",
                "환자번호",
                "환자명",
                "진료의사",
                "진료일시",
                "진료상태",
                "진료유형",
                "진료과"
        );

        List<Map<String, Object>> data = treatments.stream()
                .map(treatment -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("진료ID", treatment.getTreatmentId());
                    row.put("환자번호", treatment.getCheckInEntity() != null
                            ? treatment.getCheckInEntity().getPatientEntity().getPatientNoValue()
                            : "");
                    row.put("환자명", treatment.getCheckInEntity() != null
                            ? treatment.getCheckInEntity().getPatientEntity().getPatientName()
                            : "");
                    row.put("진료의사", treatment.getTreatmentDoc() != null ? treatment.getTreatmentDoc().getName() : "");
                    row.put("진료일시", treatment.getTreatmentDate());
                    row.put("진료상태", treatment.getTreatmentStatus() != null ? treatment.getTreatmentStatus().name() : "");
                    row.put("진료유형", treatment.getTreatmentType() != null ? treatment.getTreatmentType().name() : "");
                    row.put("진료과", treatment.getDepartmentEntity() != null ? treatment.getDepartmentEntity().getName() : "");
                    return row;
                })
                .toList();

        excelExportService.exportToExcel(headers, data, "treatments.xlsx", response);
    }
}
