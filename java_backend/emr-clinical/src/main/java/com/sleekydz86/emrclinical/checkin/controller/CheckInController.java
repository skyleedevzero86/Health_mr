package com.sleekydz86.emrclinical.checkin.controller;

import com.sleekydz86.emrclinical.checkin.service.CheckInLeaves;
import com.sleekydz86.emrclinical.checkin.service.DoctorLeaves;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDateTime;
import java.util.Set;
import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.emrclinical.checkin.dto.CheckInCreateRequest;
import com.sleekydz86.emrclinical.checkin.dto.CheckInResponse;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.checkin.service.DoctorAssigner;
import com.sleekydz86.emrclinical.checkin.service.AssignmentRequestService;
import com.sleekydz86.emrclinical.checkin.service.AssignmentService;
import com.sleekydz86.emrclinical.checkin.service.VisitSummaryService;
import com.sleekydz86.emrclinical.checkin.dto.VisitSummaryResponse;
import com.sleekydz86.emrclinical.checkin.dto.AssignmentResponse;
import com.sleekydz86.emrclinical.checkin.dto.AssignmentCandidateResponse;
import com.sleekydz86.emrclinical.checkin.dto.AssignmentReassignRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/check-in")
@RequiredArgsConstructor
public class CheckInController {

    private final CheckInService checkInService;
    private final DoctorAssigner doctorAssigner;
    private final AssignmentService assignmentService;
    private final AssignmentRequestService assignmentRequestService;
    private final VisitSummaryService visitSummaryService;
    private final DoctorLeaves doctorLeaves;
    private final CheckInLeaves checkInLeaves;

    @PostMapping("/register")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    @AuditLog(action = AuditLog.ActionType.CREATE)
    public ResponseEntity<CheckInResponse> registerCheckIn(
            @Valid @RequestBody CheckInCreateRequest request,
            @AuthUser Long userId) {
        Long resolvedUserId = doctorAssigner.resolve(request.getUserId(), request.getDepartmentId());
        CheckInEntity checkIn = checkInService.createCheckIn(
                request.getPatientNo(), resolvedUserId, request.getDepartmentId(), request.getReservationId(),
                request.getUserId() == null);
        return ResponseEntity.status(HttpStatus.CREATED).body(CheckInResponse.from(checkIn));
    }

    @GetMapping("/doctors-on-leave")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE" })
    public ResponseEntity<Set<Long>> getDoctorsOnLeave(
            @RequestParam(required = false) Long reservationId,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm") LocalDateTime at) {
        return ResponseEntity.ok(doctorLeaves.onLeave(at != null ? List.of(at) : doctorLeaves.visitTimes(reservationId)));
    }

    @GetMapping("/assignment")
    @AuthRole({ "DOCTOR", "NURSE" })
    public ResponseEntity<List<AssignmentResponse>> getAssignment(@AuthUser Long userId, @RequestParam Long patientNo) {
        return ResponseEntity.ok(assignmentService.findForPatient(userId, patientNo));
    }

    @PostMapping("/{checkInId}/reject")
    @AuthRole({ "DOCTOR" })
    public ResponseEntity<Void> rejectAssignment(@AuthUser Long userId, @PathVariable Long checkInId) {
        assignmentService.reject(userId, checkInId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{checkInId}/assignment-request")
    @AuthRole({ "STAFF" })
    public ResponseEntity<Void> requestAssignment(@AuthUser Long userId, @PathVariable Long checkInId) {
        assignmentRequestService.request(userId, checkInId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/assignments")
    @AuthRole({ "DOCTOR", "NURSE", "ADMIN" })
    public ResponseEntity<List<AssignmentResponse>> getTodayAssignments(@AuthUser Long userId) {
        return ResponseEntity.ok(assignmentService.findToday(userId));
    }

    @GetMapping("/{checkInId}/candidates")
    @AuthRole({ "NURSE", "ADMIN" })
    public ResponseEntity<List<AssignmentCandidateResponse>> getCandidates(
            @AuthUser Long userId, @PathVariable Long checkInId) {
        return ResponseEntity.ok(assignmentService.findCandidates(userId, checkInId));
    }

    @PostMapping("/{checkInId}/reassign")
    @AuthRole({ "NURSE", "ADMIN" })
    public ResponseEntity<Void> reassign(@AuthUser Long userId, @PathVariable Long checkInId,
                                         @Valid @RequestBody AssignmentReassignRequest request) {
        assignmentService.reassign(userId, checkInId, request.doctorId(), request.reason());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/today/summary")
    @AuthRole({ "STAFF", "DOCTOR", "NURSE" })
    public ResponseEntity<VisitSummaryResponse> getTodaySummary() {
        return ResponseEntity.ok(visitSummaryService.today());
    }

    @GetMapping("/{checkInId}")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<CheckInResponse> getCheckIn(
            @AuthUser Long userId,
            @PathVariable Long checkInId,
            @RequestParam(value = "reason", required = false) String reason) {
        CheckInEntity checkIn = checkInService.readCheckInById(userId, checkInId, reason);
        return ResponseEntity.ok(CheckInResponse.from(checkIn, !checkInLeaves.away(List.of(checkIn)).isEmpty()));
    }

    @GetMapping
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    public ResponseEntity<List<CheckInResponse>> getCheckIns(
            @AuthUser Long userId,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        List<CheckInEntity> checkIns = patientNo != null
                ? checkInService.readCheckInsByPatientNo(userId, patientNo, reason)
                : List.of();
        Set<Long> away = checkInLeaves.away(checkIns);
        return ResponseEntity.ok(checkIns.stream()
                .map(checkIn -> CheckInResponse.from(checkIn, away.contains(checkIn.getCheckInId())))
                .toList());
    }

    @PostMapping("/{checkInId}/complete")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public ResponseEntity<CheckInResponse> completeCheckIn(@PathVariable Long checkInId) {
        return ResponseEntity.ok(CheckInResponse.from(checkInService.completeCheckIn(checkInId)));
    }

    @PostMapping("/{checkInId}/cancel")
    @AuthRole({ "STAFF", "DOCTOR", "ADMIN", "NURSE" })
    @AuditLog(action = AuditLog.ActionType.DELETE)
    public ResponseEntity<CheckInResponse> cancelCheckIn(@PathVariable Long checkInId) {
        return ResponseEntity.ok(CheckInResponse.from(checkInService.cancelCheckIn(checkInId)));
    }
}
