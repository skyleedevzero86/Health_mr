package com.sleekydz86.emrclinical.prescription.controller;

import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.prescription.dto.*;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionSafetyService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.prescription.statistics.PrescriptionStatisticsResponse;
import com.sleekydz86.emrclinical.prescription.statistics.PrescriptionStatisticsService;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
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
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Tag(name = "처방")
@RestController
@RequestMapping("/api/prescription")
@RequiredArgsConstructor
public class PrescriptionController {

    private final PrescriptionService prescriptionService;
    private final PrescriptionStatisticsService prescriptionStatisticsService;
    private final ExcelExportService excelExportService;
    private final PrescriptionSafetyService prescriptionSafetyService;

    @Operation(summary = "처방 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN"})
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ResponseEntity<PrescriptionResponse> registerPrescription(
            @Valid @RequestBody PrescriptionCreateRequest request) {
        PrescriptionEntity prescription = prescriptionService.registerPrescription(request);
        SafetyCheckResult safetyCheck = prescriptionSafetyService.checkItems(request.getPrescriptionItems());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(PrescriptionResponse.from(prescription).withSafetyCheck(safetyCheck));
    }

    @Operation(summary = "처방 상세 조회", description = "의사 연락처와 이메일은 시스템 관리자가 아니면 일부를 가린다")
    @GetMapping("/{prescriptionId}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<PrescriptionDetailResponse> getPrescriptionDetail(
            @AuthUser Long userId,
            @PathVariable Long prescriptionId,
            @RequestParam(value = "reason", required = false) String reason) {
        PrescriptionEntity prescription = prescriptionService.readPrescriptionById(userId, prescriptionId, reason);
        return ResponseEntity.ok(PrescriptionDetailResponse.from(prescription));
    }

    @Operation(summary = "처방 목록 조회")
    @GetMapping
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<Page<PrescriptionResponse>> getAllPrescriptions(
            @AuthUser Long userId,
            
            @PageableDefault(size = 20, sort = "prescriptionDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) Long doctorId,
            @RequestParam(required = false) PrescriptionStatus status,
            @RequestParam(required = false) PrescriptionType type,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            @RequestParam(value = "reason", required = false) String reason) {

        Page<PrescriptionEntity> prescriptions;

        if (patientNo != null) {
            prescriptions = prescriptionService.readPrescriptionsByPatientNo(userId, patientNo, pageable, reason);
        } else if (doctorId != null) {
            prescriptions = prescriptionService.readPrescriptionsByDoctor(userId, doctorId, pageable, reason);
        } else if (status != null) {
            prescriptions = prescriptionService.readPrescriptionsByStatus(userId, status, pageable, reason);
        } else if (type != null) {
            prescriptions = prescriptionService.readPrescriptionsByType(userId, type, pageable, reason);
        } else {
            prescriptions = prescriptionService.readAllPrescriptions(userId, pageable, reason);
        }

        Page<PrescriptionResponse> response = prescriptions.map(PrescriptionResponse::from);
        return ResponseEntity.ok(response);
    }


    @Operation(summary = "진료의 처방 조회", description = "처방이 여러 건이면 취소하지 않은 것 가운데 가장 최근 처방을 줍니다. 모두 취소했으면 가장 최근에 취소한 처방을 줍니다. 모두 보려면 목록 주소를 씁니다.")
    @GetMapping("/treatment/{treatmentId}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<PrescriptionResponse> getPrescriptionByTreatment(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        PrescriptionEntity prescription = prescriptionService.readPrescriptionByTreatmentId(userId, treatmentId, reason);
        return ResponseEntity.ok(PrescriptionResponse.from(prescription));
    }

    @Operation(summary = "진료의 처방 목록 조회", description = "한 진료의 모든 처방을 줍니다. 취소한 처방은 뒤에 나옵니다.")
    @GetMapping("/treatment/{treatmentId}/list")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<List<PrescriptionResponse>> getPrescriptionsByTreatment(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(prescriptionService.readPrescriptionsByTreatmentId(userId, treatmentId, reason).stream()
                .map(PrescriptionResponse::from).toList());
    }

    @Operation(summary = "환자의 처방 목록 조회")
    @GetMapping("/patient/{patientNo}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<Page<PrescriptionResponse>> getPrescriptionsByPatient(
            @AuthUser Long userId,
            
            @PathVariable Long patientNo,
            @PageableDefault(size = 20, sort = "prescriptionDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<PrescriptionEntity> prescriptions = prescriptionService.readPrescriptionsByPatientNo(userId, patientNo, pageable, reason);
        Page<PrescriptionResponse> response = prescriptions.map(PrescriptionResponse::from);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "의사의 처방 목록 조회")
    @GetMapping("/doctor/{doctorId}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<Page<PrescriptionResponse>> getPrescriptionsByDoctor(
            @AuthUser Long userId,
            
            @PathVariable Long doctorId,
            @PageableDefault(size = 20, sort = "prescriptionDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<PrescriptionEntity> prescriptions = prescriptionService.readPrescriptionsByDoctor(userId, doctorId, pageable, reason);
        Page<PrescriptionResponse> response = prescriptions.map(PrescriptionResponse::from);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "상태별 처방 목록 조회")
    @GetMapping("/status/{status}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<Page<PrescriptionResponse>> getPrescriptionsByStatus(
            @AuthUser Long userId,
            
            @PathVariable PrescriptionStatus status,
            @PageableDefault(size = 20, sort = "prescriptionDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<PrescriptionEntity> prescriptions = prescriptionService.readPrescriptionsByStatus(userId, status, pageable, reason);
        Page<PrescriptionResponse> response = prescriptions.map(PrescriptionResponse::from);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "종류별 처방 목록 조회")
    @GetMapping("/type/{type}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<Page<PrescriptionResponse>> getPrescriptionsByType(
            @AuthUser Long userId,
            
            @PathVariable PrescriptionType type,
            @PageableDefault(size = 20, sort = "prescriptionDate", direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<PrescriptionEntity> prescriptions = prescriptionService.readPrescriptionsByType(userId, type, pageable, reason);
        Page<PrescriptionResponse> response = prescriptions.map(PrescriptionResponse::from);
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "기간별 처방 조회")
    @GetMapping("/date-range")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<List<PrescriptionResponse>> getPrescriptionsByDateRange(
            @AuthUser Long userId,
            
            @RequestParam LocalDate start,
            @RequestParam LocalDate end,
            @RequestParam(value = "reason", required = false) String reason) {
        List<PrescriptionEntity> prescriptions = prescriptionService.readPrescriptionsByDateRange(userId, start, end, reason);
        List<PrescriptionResponse> response = prescriptions.stream()
                .map(PrescriptionResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "오늘 처방 조회")
    @GetMapping("/today")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<List<PrescriptionResponse>> getTodayPrescriptions(
            @AuthUser Long userId,
            @RequestParam(value = "reason", required = false) String reason) {
        List<PrescriptionEntity> prescriptions = prescriptionService.readTodayPrescriptions(userId, reason);
        List<PrescriptionResponse> response = prescriptions.stream()
                .map(PrescriptionResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "처방 수정")
    @PutMapping("/{prescriptionId}")
    @AuthRole({"DOCTOR", "ADMIN"})
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<PrescriptionResponse> updatePrescription(
            @PathVariable Long prescriptionId,
            @Valid @RequestBody PrescriptionUpdateRequest request) {
        PrescriptionEntity prescription = prescriptionService.updatePrescription(prescriptionId, request);
        SafetyCheckResult safetyCheck = prescriptionSafetyService.checkItems(request.getPrescriptionItems());
        return ResponseEntity.ok(PrescriptionResponse.from(prescription).withSafetyCheck(safetyCheck));
    }

    @Operation(summary = "처방 확정")
    @PostMapping("/{prescriptionId}/prescribe")
    @AuthRole({"DOCTOR", "ADMIN"})
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<PrescriptionResponse> prescribePrescription(@PathVariable Long prescriptionId) {
        PrescriptionEntity prescription = prescriptionService.prescribePrescription(prescriptionId);
        return ResponseEntity.ok(PrescriptionResponse.from(prescription));
    }

    @Operation(summary = "처방 조제 완료")
    @PostMapping("/{prescriptionId}/dispense")
    @AuthRole({"PHARMACIST", "ADMIN"})
    public ResponseEntity<Void> dispensePrescription(@AuthUser Long userId, @PathVariable Long prescriptionId) {
        prescriptionService.dispensePrescription(userId, prescriptionId);
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "처방 취소", description = "이 처방으로 발급한 서명 처방전도 같은 사유로 함께 취소한다")
    @PostMapping("/{prescriptionId}/cancel")
    @AuthRole({"DOCTOR", "ADMIN"})
    @AuditLog(action = AuditLog.ActionType.DELETE)
    public ResponseEntity<Void> cancelPrescription(
            @AuthUser Long actorId,
            @PathVariable Long prescriptionId,
            @Valid @RequestBody PrescriptionCancelRequest request) {
        prescriptionService.cancelPrescription(actorId, prescriptionId, request.getCancelReason());
        return ResponseEntity.ok().build();
    }

    @Operation(summary = "일별 처방 통계 조회")
    @GetMapping("/statistics/daily")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<PrescriptionStatisticsResponse> getDailyStatistics(
            @RequestParam LocalDate date) {
        PrescriptionStatisticsResponse statistics = prescriptionStatisticsService.getDailyStatistics(date);
        return ResponseEntity.ok(statistics);
    }

    @Operation(summary = "기간별 처방 통계 조회")
    @GetMapping("/statistics/period")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<PrescriptionStatisticsResponse> getPeriodStatistics(
            @RequestParam LocalDate startDate,
            @RequestParam LocalDate endDate) {
        PrescriptionStatisticsResponse statistics = prescriptionStatisticsService.getPeriodStatistics(startDate, endDate);
        return ResponseEntity.ok(statistics);
    }

    @Operation(summary = "의사별 처방 통계 조회")
    @GetMapping("/statistics/doctor/{doctorId}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<PrescriptionStatisticsResponse> getDoctorStatistics(
            @PathVariable Long doctorId,
            @RequestParam LocalDate startDate,
            @RequestParam LocalDate endDate) {
        PrescriptionStatisticsResponse statistics = prescriptionStatisticsService.getDoctorStatistics(doctorId, startDate, endDate);
        return ResponseEntity.ok(statistics);
    }

    @Operation(summary = "처방 목록 엑셀 내려받기",
            description = "의사와 간호사와 약사와 관리자만 받고 원무 직원은 받지 못한다. 고른 병원의 처방만 담고 누가 받았는지 조회 기록을 남긴다")
    @GetMapping("/export")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public void exportPrescriptionsToExcel(
            @AuthUser Long userId,
            @RequestParam(value = "reason", required = false) String reason,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) Long doctorId,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            HttpServletResponse response) throws IOException {

        List<PrescriptionEntity> prescriptions = prescriptionService.readPrescriptionsForExport(
                userId, patientNo, doctorId, startDate, endDate, reason);

        List<String> headers = List.of("처방 ID", "환자 번호", "환자 이름", "처방 의사", "처방 일시", "처방 상태", "처방 유형", "메모");
        List<Map<String, Object>> data = prescriptions.stream().map(p -> {
            Map<String, Object> map = new HashMap<>();
            map.put("처방 ID", p.getPrescriptionId());
            map.put("환자 번호", p.getPatientEntity().getPatientNoValue());
            map.put("환자 이름", p.getPatientEntity().getPatientName());
            map.put("처방 의사", p.getPrescriptionDoc().getName());
            map.put("처방 일시", p.getPrescriptionDate());
            map.put("처방 상태", p.getPrescriptionStatus().name());
            map.put("처방 유형", p.getPrescriptionType().name());
            map.put("메모", p.getPrescriptionMemo() != null ? p.getPrescriptionMemo() : "");
            return map;
        }).collect(Collectors.toList());

        excelExportService.exportToExcel(headers, data, "prescriptions.xlsx", response);
    }
}


