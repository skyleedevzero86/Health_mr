package com.sleekydz86.finance.medicalfee.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.finance.medicalfee.dto.DailyMedicalFeeStatistics;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeDetailResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeRequest;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeUpdateRequest;
import com.sleekydz86.finance.medicalfee.dto.PeriodMedicalFeeStatistics;
import com.sleekydz86.finance.medicalfee.entity.MedicalFeeEntity;
import com.sleekydz86.finance.medicalfee.repository.MedicalFeeRepository;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeService;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeStatisticsService;
import com.sleekydz86.finance.payment.service.PaymentCoverageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "진료비")
@RestController
@RequestMapping("/api/medicalfee")
@RequiredArgsConstructor
public class MedicalFeeController {

    private final MedicalFeeService medicalFeeService;
    private final MedicalFeeStatisticsService medicalFeeStatisticsService;
    private final ExcelExportService excelExportService;
    private final MedicalFeeRepository medicalFeeRepository;
    private final PaymentCoverageService paymentCoverageService;

    @Operation(summary = "진료비 등록")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> registerMedicalFee(
            @Valid @RequestBody MedicalFeeRequest request,
            @RequestParam Long treatmentId) {
        MedicalFeeResponse response = medicalFeeService.createMedicalFee(request, treatmentId);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "진료비 등록 성공",
                "data", response));
    }

    @Operation(summary = "진료비 상세 조회")
    @GetMapping("/{medicalFeeId}")
    @AuthRole({ "STAFF", "ADMIN", "DOCTOR" })
    public ResponseEntity<Map<String, Object>> getMedicalFee(
            @AuthUser Long userId,
            @PathVariable Long medicalFeeId,
            @RequestParam(value = "reason", required = false) String reason) {
        MedicalFeeDetailResponse response = medicalFeeService.readMedicalFeeDetail(userId, medicalFeeId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "진료비 조회 성공",
                "data", response));
    }

    @Operation(summary = "진료비 목록 조회")
    @GetMapping
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Page<MedicalFeeResponse>> getAllMedicalFees(
            @AuthUser Long userId,
            Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<MedicalFeeResponse> medicalFees = medicalFeeService.readAllMedicalFees(userId, pageable, reason);
        return ResponseEntity.ok(medicalFees);
    }

    @Operation(summary = "진료의 진료비 조회")
    @GetMapping("/treatment/{treatmentId}")
    @AuthRole({ "STAFF", "ADMIN", "DOCTOR" })
    public ResponseEntity<Map<String, Object>> getMedicalFeesByTreatmentId(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        List<MedicalFeeResponse> medicalFees = medicalFeeService.readMedicalFeesByTreatmentId(userId, treatmentId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "진료비 조회 성공",
                "data", medicalFees));
    }

    @Operation(summary = "진료의 진료비 합계 조회")
    @GetMapping("/treatment/{treatmentId}/total")
    @AuthRole({ "STAFF", "ADMIN", "DOCTOR" })
    public ResponseEntity<Map<String, Object>> getTotalMedicalFeeByTreatmentId(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        Long totalFee = medicalFeeService.readTotalMedicalFeeByTreatmentId(userId, treatmentId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "총 진료비 조회 성공",
                "totalFee", totalFee));
    }

    @Operation(summary = "진료비 수정", description = "항목을 바꿔 급여 구분이 달라지면 시스템 관리자나 수납 정책 관리 권한이 있는 원무만 할 수 있고 변경 사유가 필요하다. "
            + "단가를 직접 바꾸거나 직접 정한 단가가 있는 항목을 바꿀 때도 같다. 구분이 같은 다른 항목으로 바꿔 수가 기준의 단가가 들어가거나 수량만 바꿀 때는 사유가 필요 없다")
    @PutMapping("/{medicalFeeId}")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> updateMedicalFee(
            @PathVariable Long medicalFeeId,
            @Valid @RequestBody MedicalFeeUpdateRequest request) {
        MedicalFeeResponse response = paymentCoverageService.changeFee(medicalFeeId, request);
        return ResponseEntity.ok(Map.of(
                "message", "진료비 수정 성공",
                "data", response));
    }

    @Operation(summary = "진료비 삭제", description = "삭제 사유가 필요하고 지우기 전 항목과 금액과 급여 구분을 사유와 함께 감사 기록에 남긴다")
    @DeleteMapping("/{medicalFeeId}")
    @AuthRole({ "ADMIN" })
    public ResponseEntity<Map<String, Object>> deleteMedicalFee(
            @PathVariable Long medicalFeeId,
            @RequestParam(required = false) String reason) {
        medicalFeeService.deleteMedicalFee(medicalFeeId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "진료비 삭제 성공"));
    }

    @Operation(summary = "일별 진료비 통계 조회")
    @GetMapping("/statistics/daily")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getDailyStatistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        if (date == null) {
            date = LocalDate.now();
        }
        DailyMedicalFeeStatistics statistics = medicalFeeStatisticsService
                .getDailyStatistics(date);
        return ResponseEntity.ok(Map.of(
                "message", "일일 진료비 통계 조회 성공",
                "data", statistics));
    }

    @Operation(summary = "기간별 진료비 통계 조회")
    @GetMapping("/statistics/period")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getPeriodStatistics(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        PeriodMedicalFeeStatistics statistics = medicalFeeStatisticsService
                .getPeriodStatistics(startDate, endDate);
        return ResponseEntity.ok(Map.of(
                "message", "기간별 진료비 통계 조회 성공",
                "data", statistics));
    }

    @Operation(summary = "진료비 엑셀 내려받기")
    @GetMapping("/export")
    @AuthRole({ "STAFF", "ADMIN" })
    public void exportMedicalFees(
            @AuthUser Long userId,
            @RequestParam(value = "reason", required = false) String reason,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long medicalTypeId,
            HttpServletResponse response) throws IOException {

        List<MedicalFeeEntity> medicalFees = medicalFeeService.readMedicalFeesForExport(userId, startDate, endDate, medicalTypeId, reason);

        List<String> headers = List.of(
                "진료비ID", "진료ID", "진료유형ID", "진료유형명", "진료유형코드",
                "진료비금액", "수량", "총금액", "생성일시");

        List<Map<String, Object>> data = new ArrayList<>();
        for (MedicalFeeEntity medicalFee : medicalFees) {
            Map<String, Object> row = new HashMap<>();
            row.put("진료비ID", medicalFee.getMedicalFeeId());
            row.put("진료ID", medicalFee.getTreatmentEntity() != null
                    ? medicalFee.getTreatmentEntity().getTreatmentId()
                    : "");
            row.put("진료유형ID",
                    medicalFee.getMedicalTypeEntity() != null
                            ? medicalFee.getMedicalTypeEntity().getMedicalTypeId()
                            : "");
            row.put("진료유형명", medicalFee.getMedicalTypeEntity() != null
                    ? medicalFee.getMedicalTypeEntity().getMedicalTypeName()
                    : "");
            row.put("진료유형코드",
                    medicalFee.getMedicalTypeEntity() != null
                            ? medicalFee.getMedicalTypeEntity().getMedicalTypeCode()
                            : "");
            row.put("진료비금액", medicalFee.getMedicalFeeAmountValue() != null ? medicalFee.getMedicalFeeAmountValue() : 0);
            row.put("수량", medicalFee.getQuantity() != null ? medicalFee.getQuantity() : 1);
            Long totalAmount = (medicalFee.getMedicalFeeAmountValue() != null ? medicalFee.getMedicalFeeAmountValue() : 0L) *
                    (medicalFee.getQuantity() != null ? medicalFee.getQuantity() : 1);
            row.put("총금액", totalAmount);
            row.put("생성일시", medicalFee.getCreatedDate() != null ? medicalFee.getCreatedDate().toString() : "");
            data.add(row);
        }

        String filename = "진료비목록_" + java.time.LocalDate.now() + ".xlsx";

        excelExportService.exportToExcel(headers, data, filename, response);
    }
}
