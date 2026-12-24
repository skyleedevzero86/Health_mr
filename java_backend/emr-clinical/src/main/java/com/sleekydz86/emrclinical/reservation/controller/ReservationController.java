package com.sleekydz86.emrclinical.reservation.controller;

import com.sleekydz86.emrclinical.checkin.service.DoctorLeaves;
import java.util.Set;
import java.util.function.Function;
import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.reservation.dto.*;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import com.sleekydz86.emrclinical.types.ReservationStatus;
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
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/reservation")
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;
    private final ExcelExportService excelExportService;
    private final DoctorLeaves doctorLeaves;

    @PostMapping("/register")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ResponseEntity<ReservationResponse> registerReservation(
            @Valid @RequestBody ReservationCreateRequest request,
            @AuthUser Long userId) {
        ReservationEntity reservation = reservationService.createReservation(request, userId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(withLeave(List.of(reservation)).apply(reservation));
    }

    @GetMapping
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<Page<ReservationResponse>> getAllReservations(
            @AuthUser Long actorId,
            
            @PageableDefault(size = 20, sort = "reservationDate", direction = Sort.Direction.ASC) Pageable pageable,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) ReservationStatus status,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            @RequestParam(value = "reason", required = false) String reason) {

        Page<ReservationEntity> reservations;

        if (patientNo != null) {
            reservations = reservationService.readReservationsByPatientNo(actorId, patientNo, pageable, reason);
        } else if (status != null) {
            reservations = reservationService.readReservationsByStatus(actorId, status, pageable, reason);
        } else {
            reservations = reservationService.readAllReservations(actorId, pageable, reason);
        }

        Page<ReservationResponse> response = reservations.map(withLeave(reservations.getContent()));
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{reservationId}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<ReservationDetailResponse> getReservationDetail(
            @AuthUser Long actorId,
            @PathVariable Long reservationId,
            @RequestParam(value = "reason", required = false) String reason) {
        ReservationEntity reservation = reservationService.readReservationById(actorId, reservationId, reason);
        return ResponseEntity.ok(ReservationDetailResponse.from(reservation));
    }

    @GetMapping("/patient/{patientNo}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<Page<ReservationResponse>> getReservationsByPatient(
            @AuthUser Long actorId,
            
            @PathVariable Long patientNo,
            @PageableDefault(size = 20, sort = "reservationDate", direction = Sort.Direction.ASC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<ReservationEntity> reservations = reservationService.readReservationsByPatientNo(actorId, patientNo, pageable, reason);
        Page<ReservationResponse> response = reservations.map(withLeave(reservations.getContent()));
        return ResponseEntity.ok(response);
    }

    @GetMapping("/date/{date}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<List<ReservationResponse>> getReservationsByDate(
            @AuthUser Long actorId,
            @PathVariable LocalDate date,
            @RequestParam(value = "reason", required = false) String reason) {
        List<ReservationEntity> reservations = reservationService.readReservationsByDate(actorId, date, reason);
        List<ReservationResponse> response = reservations.stream()
                .map(withLeave(reservations))
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/date-range")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<List<ReservationResponse>> getReservationsByDateRange(
            @AuthUser Long actorId,
            
            @RequestParam LocalDate start,
            @RequestParam LocalDate end,
            @RequestParam(value = "reason", required = false) String reason) {
        List<ReservationEntity> reservations = reservationService.readReservationsByDateRange(actorId, start, end, reason);
        List<ReservationResponse> response = reservations.stream()
                .map(withLeave(reservations))
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/today")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<List<ReservationResponse>> getTodayReservations(
            @AuthUser Long actorId,
            @RequestParam(value = "reason", required = false) String reason) {
        List<ReservationEntity> reservations = reservationService.readTodayReservations(actorId, reason);
        List<ReservationResponse> response = reservations.stream()
                .map(withLeave(reservations))
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/status/{status}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<Page<ReservationResponse>> getReservationsByStatus(
            @AuthUser Long actorId,
            
            @PathVariable ReservationStatus status,
            @PageableDefault(size = 20, sort = "reservationDate", direction = Sort.Direction.ASC) Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        Page<ReservationEntity> reservations = reservationService.readReservationsByStatus(actorId, status, pageable, reason);
        Page<ReservationResponse> response = reservations.map(withLeave(reservations.getContent()));
        return ResponseEntity.ok(response);
    }

    @GetMapping("/doctor/{doctorId}")
    @AuthRole({"DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<List<ReservationResponse>> getReservationsByDoctor(
            @AuthUser Long actorId,
            
            @PathVariable Long doctorId,
            @RequestParam(required = false) LocalDate date,
            @RequestParam(value = "reason", required = false) String reason) {
        List<ReservationEntity> reservations = reservationService.readReservationsByDoctor(actorId, doctorId, date, reason);
        List<ReservationResponse> response = reservations.stream()
                .map(withLeave(reservations))
                .collect(Collectors.toList());
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{reservationId}")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<ReservationResponse> updateReservation(
            @PathVariable Long reservationId,
            @Valid @RequestBody ReservationUpdateRequest request) {
        ReservationEntity reservation = reservationService.updateReservation(reservationId, request);
        return ResponseEntity.ok(withLeave(List.of(reservation)).apply(reservation));
    }

    @PostMapping("/{reservationId}/cancel")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<Void> cancelReservation(
            @PathVariable Long reservationId,
            @Valid @RequestBody ReservationCancelRequest request) {
        reservationService.cancelReservation(reservationId, request.getCancelReason());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{reservationId}/confirm")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<Void> confirmReservation(@PathVariable Long reservationId) {
        reservationService.confirmReservation(reservationId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{reservationId}/complete")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<Void> completeReservation(@PathVariable Long reservationId) {
        reservationService.completeReservation(reservationId);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/export")
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public void exportReservationsToExcel(
            @AuthUser Long actorId,
            @RequestParam(value = "reason", required = false) String reason,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate,
            HttpServletResponse response) throws IOException {

        List<ReservationEntity> reservations = reservationService.readReservationsForExport(
                actorId, patientNo, startDate, endDate, reason);

        List<String> headers = List.of("예약 ID", "환자 번호", "환자 이름", "예약 일시", "예약 상태", "담당 직원");
        List<Map<String, Object>> data = reservations.stream().map(r -> Map.of(
                "예약 ID", r.getReservationId(),
                "환자 번호", r.getPatientEntity().getPatientNo(),
                "환자 이름", r.getPatientEntity().getPatientName(),
                "예약 일시", r.getReservationDate(),
                "예약 상태", r.getReservationStatus().name(),
                "담당 직원", r.getUserEntity() != null ? r.getUserEntity().getName() : ""
        )).collect(Collectors.toList());

        excelExportService.exportToExcel(headers, data, "reservations.xlsx", response);
    }

    private Function<ReservationEntity, ReservationResponse> withLeave(List<ReservationEntity> reservations) {
        Set<Long> conflicting = doctorLeaves.conflicting(reservations);
        return reservation -> ReservationResponse.from(reservation, conflicting.contains(reservation.getReservationId()));
    }
}
