package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.dto.AssignmentCandidateResponse;
import com.sleekydz86.emrclinical.checkin.dto.AssignmentResponse;
import com.sleekydz86.emrclinical.checkin.entity.AssignmentAction;
import com.sleekydz86.emrclinical.checkin.entity.CheckInAssignmentHistoryEntity;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.entity.CheckInReassignGrantEntity;
import com.sleekydz86.emrclinical.checkin.entity.CheckInRejectionEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInAssignmentHistoryRepository;
import com.sleekydz86.emrclinical.checkin.repository.CheckInReassignGrantRepository;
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
    private final CheckInReassignGrantRepository grantRepository;
    private final UserMembershipQuery membershipQuery;

    @Transactional
    public List<AssignmentResponse> findToday(Long actorId) {
        if (TenantContext.isAdmin()) {
            return findWaitingForAdmin(actorId);
        }
        String institution = TenantContext.requireTenantId();
        UserEntity actor = userService.getUserInInstitution(actorId);
        List<CheckInEntity> checkIns = todayAndCarriedOver(institution);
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
        List<AssignmentResponse> responses = new ArrayList<>();
        for (String institution : requireGrantedInstitutions(actorId)) {
            List<CheckInEntity> waiting = todayAndCarriedOver(institution).stream()
                    .filter(checkIn -> checkIn.getCheckInStatus() == CheckInStatus.PENDING && isWaiting(checkIn))
                    .toList();
            responses.addAll(toResponses(waiting, actor, institution, rejectionsOf(waiting)));
        }
        if (!responses.isEmpty()) {
            auditService.logRead(actorId, "CheckInAssignment", "today", "배정 대기 환자 확인");
        }
        return responses;
    }

    private List<CheckInEntity> todayAndCarriedOver(String institution) {
        LocalDate today = LocalDate.now();
        return Stream.concat(
                        checkInRepository.findCarriedOver(today, institution).stream(),
                        checkInRepository.findByDayAndInttCd(today, institution).stream())
                .toList();
    }

    private List<String> requireGrantedInstitutions(Long actorId) {
        List<String> institutions = grantRepository.findByUserIdAndActiveMarker(actorId, 1).stream()
                .map(CheckInReassignGrantEntity::getInttCd)
                .filter(institution -> membershipQuery
                        .findByUserIdAndInstitutionCode(actorId, institution).isPresent())
                .distinct()
                .toList();
        if (institutions.isEmpty()) {
            throw new ForbiddenException("다시 배정 권한이 없습니다.");
        }
        return institutions;
    }

    private CheckInEntity findForReassign(Long actorId, Long checkInId, boolean forUpdate) {
        List<String> institutions = TenantContext.isAdmin()
                ? requireGrantedInstitutions(actorId)
                : List.of(TenantContext.requireTenantId());
        for (String institution : institutions) {
            var found = forUpdate
                    ? checkInRepository.findByCheckInIdAndInttCdForUpdate(checkInId, institution)
                    : checkInRepository.findByCheckInIdAndInttCd(checkInId, institution);
            if (found.isPresent()) {
                return found.get();
            }
        }
        throw new NotFoundException("접수를 찾을 수 없습니다. ID: " + checkInId);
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
        CheckInEntity checkIn = findForReassign(actorId, checkInId, false);
        String institution = checkIn.getInttCd();
        List<CheckInRejectionEntity> rejections = rejectionRepository.findByCheckInId(checkInId);
        requireReassignRight(checkIn, actorId, institution, rejections);
        Set<Long> available = Set.copyOf(doctorAssigner.candidates(institution, departmentOf(checkIn), rejectorIds(rejections)));
        return userRepository.findActiveByInstitution(institution).stream()
                .filter(user -> available.contains(user.getId()))
                .map(user -> new AssignmentCandidateResponse(user.getId(), user.getName()))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reassign(Long actorId, Long checkInId, Long doctorId, String reason) {
        String note = reason == null || reason.isBlank() ? null : reason.trim();
        if (TenantContext.isAdmin() && note == null) {
            throw new BusinessException("관리자는 다시 배정 사유를 입력해야 합니다.");
        }
        CheckInEntity checkIn = findForReassign(actorId, checkInId, true);
        String institution = checkIn.getInttCd();
        List<CheckInRejectionEntity> rejections = rejectionRepository.findByCheckInId(checkInId);
        requireReassignRight(checkIn, actorId, institution, rejections);
        requireNotStarted(checkIn);
        if (!isWaiting(checkIn)) {
            throw new DuplicateException("이미 담당 의사가 배정된 접수입니다.");
        }
        if (!doctorAssigner.candidates(institution, departmentOf(checkIn), rejectorIds(rejections)).contains(doctorId)) {
            throw new BusinessException("업무 대기 중이고 이 환자를 거절하지 않은 같은 진료과 의사만 배정할 수 있습니다.");
        }
        checkIn.reassign(userService.getUserById(doctorId));
        checkInRepository.saveAndFlush(checkIn);
        historyRepository.save(new CheckInAssignmentHistoryEntity(
                institution, checkInId, doctorId, actorId, AssignmentAction.REASSIGNED, note));
        auditService.logAuditRequired(actorId, "REASSIGN", "CheckInAssignment", String.valueOf(checkInId),
                Map.of("waiting", true),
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

    private void requireReassignRight(CheckInEntity checkIn, Long actorId, String institution,
                                      List<CheckInRejectionEntity> rejections) {
        if (TenantContext.isAdmin()) {
            return;
        }
        if (!responsibleNurses.find(institution, departmentOf(checkIn), lastRejector(rejections)).contains(actorId)) {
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
        List<AssignmentResponse> responses = new ArrayList<>();
        for (CheckInEntity checkIn : checkIns) {
            Long checkInId = checkIn.getCheckInId();
            boolean waiting = isWaiting(checkIn);
            boolean open = checkIn.getCheckInStatus() == CheckInStatus.PENDING;
            boolean canReassign = open && waiting && (TenantContext.isAdmin()
                    || actor.getRole() == RoleType.NURSE && responsibleNurses.find(institution, departmentOf(checkIn),
                    lastRejector(rejections.getOrDefault(checkInId, List.of()))).contains(actor.getId()));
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
                    checkIn.getCheckinDay()));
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
