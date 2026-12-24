package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.dto.AssignmentCandidateResponse;
import com.sleekydz86.emrclinical.checkin.dto.AssignmentResponse;
import com.sleekydz86.emrclinical.checkin.entity.AssignmentAction;
import com.sleekydz86.emrclinical.checkin.entity.CheckInAssignmentHistoryEntity;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.entity.CheckInRejectionEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInAssignmentHistoryRepository;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRejectionRepository;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class AssignmentService {

    private final CheckInRepository checkInRepository;
    private final CheckInRejectionRepository rejectionRepository;
    private final CheckInAssignmentHistoryRepository historyRepository;
    private final TreatmentRepository treatmentRepository;
    private final UserService userService;
    private final UserRepository userRepository;
    private final DoctorAssigner doctorAssigner;
    private final ResponsibleNurses responsibleNurses;
    private final AssignmentNotifier assignmentNotifier;
    private final AuditService auditService;
    private final DoctorLeaves doctorLeaves;
    private final CheckInLeaves checkInLeaves;

    @Transactional
    public List<AssignmentResponse> findToday(Long actorId) {
        if (TenantContext.isAdmin()) {
            return findWaitingForAdmin(actorId);
        }
        String institution = TenantContext.requireTenantId();
        UserEntity actor = userService.getUserInInstitution(actorId);
        List<CheckInEntity> checkIns = openCheckIns(institution);
        Map<Long, List<CheckInRejectionEntity>> rejections = rejectionsOf(checkIns);
        List<CheckInEntity> visible = checkIns.stream()
                .filter(checkIn -> isVisible(checkIn, actor, institution, rejections.getOrDefault(checkIn.getCheckInId(), List.of())))
                .toList();
        List<AssignmentResponse> responses = toResponses(visible, actor, institution, rejections);
        if (!responses.isEmpty()) {
            auditService.logRead(actorId, "CheckInAssignment", "today", "배정 현황 확인");
        }
        return responses;
    }

    private List<AssignmentResponse> findWaitingForAdmin(Long actorId) {
        UserEntity actor = userService.getUserById(actorId);
        String institution = TenantContext.requireTenantId();
        List<CheckInEntity> checkIns = openCheckIns(institution);
        Set<Long> away = checkInLeaves.away(checkIns);
        List<CheckInEntity> waiting = checkIns.stream()
                .filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.PENDING && isWaiting(checkIn)
                        || away.contains(checkIn.getCheckInId()))
                .toList();
        List<AssignmentResponse> responses = toResponses(waiting, actor, institution, rejectionsOf(waiting));
        if (!responses.isEmpty()) {
            auditService.logRead(actorId, "CheckInAssignment", "today", "배정 대기 환자 확인");
        }
        return responses;
    }

    private List<CheckInEntity> openCheckIns(String institution) {
        List<CheckInEntity> checkIns = todayAndCarriedOver(institution);
        Set<Long> listed = checkIns.stream().map(CheckInEntity::getCheckInId).collect(Collectors.toSet());
        List<CheckInEntity> yesterday = checkInRepository.findByDayAndInttCd(LocalDate.now().minusDays(1), institution).stream()
                .filter(checkIn -> !listed.contains(checkIn.getCheckInId()))
                .toList();
        Set<Long> away = checkInLeaves.away(yesterday);
        return Stream.concat(yesterday.stream().filter(checkIn -> away.contains(checkIn.getCheckInId())), checkIns.stream())
                .toList();
    }

    private List<CheckInEntity> todayAndCarriedOver(String institution) {
        LocalDate today = LocalDate.now();
        return Stream.concat(
                        checkInRepository.findCarriedOver(today, institution).stream(),
                        checkInRepository.findByDayAndInttCd(today, institution).stream())
                .toList();
    }

    private CheckInEntity findForReassign(Long checkInId, boolean forUpdate) {
        String institution = TenantContext.requireTenantId();
        return (forUpdate
                ? checkInRepository.findByCheckInIdAndInttCdForUpdate(checkInId, institution)
                : checkInRepository.findByCheckInIdAndInttCd(checkInId, institution))
                .orElseThrow(() -> new NotFoundException("접수를 찾을 수 없습니다. ID: " + checkInId));
    }

    @Transactional
    public List<AssignmentResponse> findForPatient(Long actorId, Long patientNo) {
        String institution = TenantContext.requireTenantId();
        UserEntity actor = userService.getUserInInstitution(actorId);
        LocalDate today = LocalDate.now();
        List<CheckInEntity> checkIns = Stream.concat(
                        checkInRepository.findCarriedOver(today, institution).stream()
                                .filter(checkIn -> Objects.equals(checkIn.getPatientEntity().getPatientNoValue(), patientNo)),
                        checkInRepository.findByPatientNoAndInttCd(patientNo, institution).stream()
                                .filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.PENDING)
                                .filter(checkIn -> today.equals(checkIn.getCheckinDay())))
                .toList();
        Map<Long, List<CheckInRejectionEntity>> rejections = rejectionsOf(checkIns);
        List<CheckInEntity> visible = checkIns.stream()
                .filter(checkIn -> isAssignee(checkIn, actorId)
                        || isAssistingNurse(checkIn, actor, institution, rejections.getOrDefault(checkIn.getCheckInId(), List.of())))
                .toList();
        List<AssignmentResponse> responses = toResponses(visible, actor, institution, rejections);
        if (!responses.isEmpty()) {
            auditService.logRead(actorId, "Patient", String.valueOf(patientNo), "배정 환자 확인");
        }
        return responses;
    }

    @Transactional
    public void reject(Long actorId, Long checkInId) {
        String institution = TenantContext.requireTenantId();
        CheckInEntity checkIn = lock(checkInId, institution);
        if (!isAssignee(checkIn, actorId)) {
            throw new ForbiddenException("배정받은 의사만 거절할 수 있습니다.");
        }
        requireNotStarted(checkIn);
        rejectionRepository.saveAndFlush(new CheckInRejectionEntity(institution, checkInId, actorId));
        checkIn.reassign(null);
        checkInRepository.saveAndFlush(checkIn);
        historyRepository.save(new CheckInAssignmentHistoryEntity(
                institution, checkInId, actorId, actorId, AssignmentAction.REJECTED));
        auditService.logAuditRequired(actorId, "REJECT", "CheckInAssignment", String.valueOf(checkInId),
                Map.of("doctorId", actorId), Map.of("waiting", true), null, null);
        assignmentNotifier.notifyRejection(checkIn, actorId);
    }

    @Transactional(readOnly = true)
    public List<AssignmentCandidateResponse> findCandidates(Long actorId, Long checkInId) {
        CheckInEntity checkIn = findForReassign(checkInId, false);
        String institution = checkIn.getInttCd();
        List<CheckInRejectionEntity> rejections = rejectionRepository.findByCheckInId(checkInId);
        requireReassignRight(checkIn, actorId, institution, rejections);
        Set<Long> available = Set.copyOf(doctorAssigner.candidates(institution, departmentOf(checkIn), rejectorIds(rejections)));
        Set<Long> away = doctorLeaves.onLeave(doctorLeaves.visitTimes(checkIn.getReservationId()));
        return userRepository.findActiveByInstitution(institution).stream()
                .filter(user -> available.contains(user.getId()) && !away.contains(user.getId()))
                .map(user -> new AssignmentCandidateResponse(user.getId(), user.getName()))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reassign(Long actorId, Long checkInId, Long doctorId, String reason) {
        String note = reason == null || reason.isBlank() ? null : reason.trim();
        if (TenantContext.isAdmin() && note == null) {
            throw new BusinessException("관리자는 다시 배정 사유를 입력해야 합니다.");
        }
        CheckInEntity checkIn = findForReassign(checkInId, true);
        String institution = checkIn.getInttCd();
        List<CheckInRejectionEntity> rejections = rejectionRepository.findByCheckInId(checkInId);
        requireReassignRight(checkIn, actorId, institution, rejections);
        Long previous = isWaiting(checkIn) ? null : checkIn.getUserEntity().getId();
        List<TreatmentEntity> treatments = List.of();
        if (previous == null) {
            requireNotStarted(checkIn);
        } else {
            treatments = treatmentRepository.findByCheckInIdAndInttCdForUpdate(checkInId, institution);
        }
        Set<Long> away = doctorLeaves.lockAndFind(
                Stream.of(doctorId, previous).filter(Objects::nonNull).collect(Collectors.toSet()),
                doctorLeaves.visitTimes(checkIn.getReservationId()));
        if (previous != null && (!away.contains(previous) || hasBegun(checkIn, treatments))) {
            requireNotStarted(checkIn);
            throw new DuplicateException("이미 담당 의사가 배정된 접수입니다.");
        }
        if (away.contains(doctorId)) {
            throw new BusinessException("휴진 중인 의사에게는 배정할 수 없습니다. 다른 의사를 골라 주세요.");
        }
        if (!doctorAssigner.candidates(institution, departmentOf(checkIn), rejectorIds(rejections)).contains(doctorId)) {
            throw new BusinessException("업무 대기 중이고 이 환자를 거절하지 않은 같은 진료과 의사만 배정할 수 있습니다.");
        }
        UserEntity doctor = userService.getUserById(doctorId);
        if (previous == null) {
            checkIn.reassign(doctor);
        } else {
            checkIn.replaceDoctorOnLeave(doctor);
        }
        checkInRepository.saveAndFlush(checkIn);
        treatments.stream()
                .filter(treatment -> Objects.equals(treatment.getTreatmentDoc().getId(), previous))
                .forEach(treatment -> treatment.update(null, null, doctor));
        historyRepository.save(new CheckInAssignmentHistoryEntity(
                institution, checkInId, doctorId, actorId, AssignmentAction.REASSIGNED, note));
        auditService.logAuditRequired(actorId, "REASSIGN", "CheckInAssignment", String.valueOf(checkInId),
                previous != null ? Map.of("doctorId", previous, "doctorOnLeave", true) : Map.of("waiting", true),
                note != null ? Map.of("doctorId", doctorId, "reason", note) : Map.of("doctorId", doctorId), null, null);
        assignmentNotifier.notifyAssignment(checkIn);
    }

    private CheckInEntity lock(Long checkInId, String institution) {
        return checkInRepository.findByCheckInIdAndInttCdForUpdate(checkInId, institution)
                .orElseThrow(() -> new NotFoundException("접수를 찾을 수 없습니다. ID: " + checkInId));
    }

    private void requireNotStarted(CheckInEntity checkIn) {
        if (checkIn.getCheckInStatus() != CheckInStatus.PENDING
                || !treatmentRepository.findByCheckInEntity_CheckInId(checkIn.getCheckInId()).isEmpty()) {
            throw new BusinessException("이미 진료가 시작되었거나 끝난 접수는 배정을 바꿀 수 없습니다.");
        }
    }

    private static boolean hasBegun(CheckInEntity checkIn, List<TreatmentEntity> treatments) {
        return !CheckInLeaves.awaitsDoctor(checkIn)
                || treatments.stream().anyMatch(treatment -> treatment.getTreatmentStatus() != TreatmentStatus.PENDING);
    }

    private static Long doctorForNurses(CheckInEntity checkIn, List<CheckInRejectionEntity> rejections) {
        return isWaiting(checkIn) ? lastRejector(rejections) : checkIn.getUserEntity().getId();
    }

    private void requireReassignRight(CheckInEntity checkIn, Long actorId, String institution,
                                      List<CheckInRejectionEntity> rejections) {
        if (TenantContext.isAdmin()) {
            return;
        }
        boolean onLeave = !isWaiting(checkIn) && doctorLeaves.onLeave(doctorLeaves.visitTimes(checkIn.getReservationId()))
                .contains(checkIn.getUserEntity().getId());
        Long doctorId = onLeave ? checkIn.getUserEntity().getId() : lastRejector(rejections);
        if (!responsibleNurses.find(institution, departmentOf(checkIn), doctorId).contains(actorId)) {
            throw new ForbiddenException("이 환자의 담당 간호사만 다시 배정할 수 있습니다.");
        }
    }

    private Map<Long, List<CheckInRejectionEntity>> rejectionsOf(List<CheckInEntity> checkIns) {
        if (checkIns.isEmpty()) {
            return Map.of();
        }
        return rejectionRepository.findByCheckInIdIn(checkIns.stream().map(CheckInEntity::getCheckInId).toList())
                .stream()
                .collect(Collectors.groupingBy(CheckInRejectionEntity::getCheckInId));
    }

    private boolean isVisible(CheckInEntity checkIn, UserEntity actor, String institution,
                              List<CheckInRejectionEntity> rejections) {
        if (actor.getRole() == RoleType.DOCTOR) {
            return isAssignee(checkIn, actor.getId()) || rejectorIds(rejections).contains(actor.getId());
        }
        return isAssistingNurse(checkIn, actor, institution, rejections);
    }

    private boolean isAssistingNurse(CheckInEntity checkIn, UserEntity actor, String institution,
                                     List<CheckInRejectionEntity> rejections) {
        if (actor.getRole() != RoleType.NURSE) {
            return false;
        }
        Long doctorId = isWaiting(checkIn) ? lastRejector(rejections) : checkIn.getUserEntity().getId();
        if (actor.getDepartment() != null && departmentOf(checkIn) != null
                && Objects.equals(actor.getDepartment().getId(), departmentOf(checkIn))) {
            return true;
        }
        return responsibleNurses.find(institution, departmentOf(checkIn), doctorId).contains(actor.getId());
    }

    private List<AssignmentResponse> toResponses(List<CheckInEntity> checkIns, UserEntity actor, String institution,
                                                 Map<Long, List<CheckInRejectionEntity>> rejections) {
        if (checkIns.isEmpty()) {
            return List.of();
        }
        Map<Long, List<CheckInAssignmentHistoryEntity>> histories = historyRepository
                .findByCheckInIdInOrderByHistoryIdAsc(checkIns.stream().map(CheckInEntity::getCheckInId).toList())
                .stream()
                .collect(Collectors.groupingBy(CheckInAssignmentHistoryEntity::getCheckInId));
        List<Long> userIds = histories.values().stream()
                .flatMap(List::stream)
                .flatMap(entry -> Stream.of(entry.getDoctorId(), entry.getActorId()))
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, String> names = userIds.isEmpty() ? Map.of() : userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getName, (first, second) -> first));
        Set<Long> away = checkInLeaves.away(checkIns);
        List<AssignmentResponse> responses = new ArrayList<>();
        for (CheckInEntity checkIn : checkIns) {
            Long checkInId = checkIn.getCheckInId();
            boolean waiting = isWaiting(checkIn);
            boolean open = checkIn.getCheckInStatus() == CheckInStatus.PENDING;
            boolean onLeave = away.contains(checkInId);
            boolean canReassign = (open && waiting || onLeave) && (TenantContext.isAdmin()
                    || actor.getRole() == RoleType.NURSE && responsibleNurses.find(institution, departmentOf(checkIn),
                    doctorForNurses(checkIn, rejections.getOrDefault(checkInId, List.of()))).contains(actor.getId()));
            responses.add(new AssignmentResponse(checkInId,
                    checkIn.getPatientEntity().getPatientNoValue(),
                    checkIn.getPatientEntity().getPatientName(),
                    checkIn.getDepartmentEntity() != null ? checkIn.getDepartmentEntity().getName() : null,
                    waiting ? null : checkIn.getUserEntity().getName(),
                    checkIn.getCheckInStatus().name(),
                    waiting,
                    open && actor.getRole() == RoleType.DOCTOR && isAssignee(checkIn, actor.getId()),
                    canReassign,
                    histories.getOrDefault(checkInId, List.of()).stream()
                            .map(entry -> new AssignmentResponse.History(entry.getAction().name(),
                                    nameOf(names, entry.getDoctorId()), nameOf(names, entry.getActorId()),
                                    entry.getReason(),
                                    entry.getOccurredAt()))
                            .toList(),
                    checkIn.getCheckinDay(),
                    onLeave));
        }
        return responses;
    }

    private static String nameOf(Map<Long, String> names, Long userId) {
        return userId != null ? names.get(userId) : null;
    }

    private boolean isAssignee(CheckInEntity checkIn, Long userId) {
        return checkIn.getUserEntity() != null && Objects.equals(checkIn.getUserEntity().getId(), userId);
    }

    private static boolean isWaiting(CheckInEntity checkIn) {
        return checkIn.getUserEntity() == null || checkIn.getUserEntity().getRole() != RoleType.DOCTOR;
    }

    private static Long departmentOf(CheckInEntity checkIn) {
        return checkIn.getDepartmentEntity() != null ? checkIn.getDepartmentEntity().getId() : null;
    }

    private static Set<Long> rejectorIds(List<CheckInRejectionEntity> rejections) {
        return rejections.stream().map(CheckInRejectionEntity::getUserId).collect(Collectors.toSet());
    }

    private static Long lastRejector(List<CheckInRejectionEntity> rejections) {
        return rejections.stream()
                .max(Comparator.comparing(CheckInRejectionEntity::getRejectedAt))
                .map(CheckInRejectionEntity::getUserId)
                .orElse(null);
    }
}
