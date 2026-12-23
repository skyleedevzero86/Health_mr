package com.sleekydz86.emrclinical;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInAssignmentHistoryEntity;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.entity.CheckInReassignGrantEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInReassignGrantRepository;
import com.sleekydz86.emrclinical.checkin.repository.CheckInAssignmentHistoryRepository;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRejectionRepository;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.checkin.service.AssignmentNotifier;
import com.sleekydz86.emrclinical.checkin.service.AssignmentService;
import com.sleekydz86.emrclinical.checkin.service.DoctorAssigner;
import com.sleekydz86.emrclinical.checkin.service.ResponsibleNurses;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AssignmentRejectTest {

    private final CheckInRepository checkIns = mock(CheckInRepository.class);
    private final CheckInRejectionRepository rejections = mock(CheckInRejectionRepository.class);
    private final CheckInAssignmentHistoryRepository histories = mock(CheckInAssignmentHistoryRepository.class);
    private final TreatmentRepository treatments = mock(TreatmentRepository.class);
    private final DoctorAssigner assigner = mock(DoctorAssigner.class);
    private final ResponsibleNurses responsible = mock(ResponsibleNurses.class);
    private final AssignmentNotifier notifier = mock(AssignmentNotifier.class);
    private final CheckInReassignGrantRepository grants = mock(CheckInReassignGrantRepository.class);
    private final UserInstitutionRepository memberships = mock(UserInstitutionRepository.class);
    private final AssignmentService service = new AssignmentService(checkIns, rejections, histories, treatments,
            null, null, assigner, responsible, notifier, mock(AuditService.class), grants, new com.sleekydz86.domain.user.service.UserMembershipQuery(null, memberships));

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private CheckInEntity pendingCheckIn(Long assigneeId, RoleType role) {
        UserEntity assignee = mock(UserEntity.class);
        when(assignee.getId()).thenReturn(assigneeId);
        when(assignee.getRole()).thenReturn(role);
        DepartmentEntity department = mock(DepartmentEntity.class);
        when(department.getId()).thenReturn(3L);
        CheckInEntity checkIn = mock(CheckInEntity.class);
        when(checkIn.getCheckInId()).thenReturn(1L);
        when(checkIn.getInttCd()).thenReturn("T001");
        when(checkIn.getUserEntity()).thenReturn(assignee);
        when(checkIn.getDepartmentEntity()).thenReturn(department);
        when(checkIn.getCheckInStatus()).thenReturn(CheckInStatus.PENDING);
        when(checkIns.findByCheckInIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(checkIn));
        return checkIn;
    }

    @Test
    @DisplayName("다른 진료과로 옮긴 지정 간호사에게는 환자를 보여주지 않는다")
    void movedNurseSeesNothing() {
        // given
        UserService users = mock(UserService.class);
        DepartmentEntity other = mock(DepartmentEntity.class);
        when(other.getId()).thenReturn(4L);
        UserEntity moved = mock(UserEntity.class);
        when(moved.getId()).thenReturn(22L);
        when(moved.getRole()).thenReturn(RoleType.NURSE);
        when(moved.getDepartment()).thenReturn(other);
        when(users.getUserInInstitution(22L)).thenReturn(moved);
        CheckInEntity checkIn = pendingCheckIn(5L, RoleType.DOCTOR);
        when(checkIn.getCheckinDay()).thenReturn(LocalDate.now());
        when(checkIns.findByPatientNoAndInttCd(7L, "T001")).thenReturn(List.of(checkIn));
        when(responsible.find("T001", 3L, 5L)).thenReturn(List.of(21L));
        AssignmentService target = new AssignmentService(checkIns, rejections, histories, treatments,
                users, null, assigner, responsible, notifier, mock(AuditService.class), grants, new com.sleekydz86.domain.user.service.UserMembershipQuery(null, memberships));

        // when
        var found = target.findForPatient(22L, 7L);

        // then
        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName("배정받지 않은 의사는 거절할 수 없다")
    void onlyAssigneeCanReject() {
        // given
        pendingCheckIn(5L, RoleType.DOCTOR);

        // when then
        assertThatThrownBy(() -> service.reject(6L, 1L)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(rejections);
    }

    @Test
    @DisplayName("거절하면 다른 의사에게 자동으로 배정하지 않고 대기로 두며 간호사에게 알린다")
    void rejectionLeavesPatientWaiting() {
        // given
        CheckInEntity checkIn = pendingCheckIn(5L, RoleType.DOCTOR);

        // when
        service.reject(5L, 1L);

        // then
        verify(checkIn).reassign(null);
        verify(notifier).notifyRejection(checkIn, 5L);
        verifyNoInteractions(assigner);
    }

    @Test
    @DisplayName("담당 간호사가 아니면 다시 배정할 수 없다")
    void onlyResponsibleNurseCanReassign() {
        // given
        CheckInEntity checkIn = pendingCheckIn(9L, RoleType.STAFF);
        when(responsible.find("T001", 3L, null)).thenReturn(List.of(21L));

        // when then
        assertThatThrownBy(() -> service.reassign(22L, 1L, 6L, null)).isInstanceOf(ForbiddenException.class);
        verify(checkIn, never()).reassign(any());
    }

    @Test
    @DisplayName("이미 의사가 배정된 접수는 다시 배정할 수 없다")
    void assignedCheckInCannotBeReassigned() {
        // given
        CheckInEntity checkIn = pendingCheckIn(5L, RoleType.DOCTOR);
        when(responsible.find("T001", 3L, null)).thenReturn(List.of(21L));

        // when then
        assertThatThrownBy(() -> service.reassign(21L, 1L, 6L, null)).isInstanceOf(DuplicateException.class);
        verify(checkIn, never()).reassign(any());
    }

    @Test
    @DisplayName("업무 대기 중이 아닌 의사에게는 배정할 수 없다")
    void unavailableDoctorIsRefused() {
        // given
        CheckInEntity checkIn = pendingCheckIn(9L, RoleType.STAFF);
        when(responsible.find("T001", 3L, null)).thenReturn(List.of(21L));
        when(assigner.candidates("T001", 3L, Set.of())).thenReturn(List.of(7L));

        // when then
        assertThatThrownBy(() -> service.reassign(21L, 1L, 6L, null)).isInstanceOf(BusinessException.class);
        verify(checkIn, never()).reassign(any());
    }

    private void enterAsAdmin() {
        TenantContext.clear();
        TenantContext.setAdmin(true);
    }

    private void grant(Long userId, boolean member) {
        when(grants.findByUserIdAndActiveMarker(userId, 1)).thenReturn(List.of(CheckInReassignGrantEntity.builder()
                .inttCd("T001").userId(userId).activeMarker(1).build()));
        when(memberships.findByUserIdAndInstitutionCode(userId, "T001"))
                .thenReturn(member ? Optional.of(mock(UserInstitution.class)) : Optional.empty());
    }

    @Test
    @DisplayName("권한 부여가 없거나 소속이 아닌 관리자는 다시 배정할 수 없다")
    void adminNeedsGrantAndMembership() {
        // given
        CheckInEntity checkIn = pendingCheckIn(9L, RoleType.STAFF);
        enterAsAdmin();
        grant(31L, false);

        // when then
        assertThatThrownBy(() -> service.reassign(30L, 1L, 6L, "업무 조정")).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.reassign(31L, 1L, 6L, "업무 조정")).isInstanceOf(ForbiddenException.class);
        verify(checkIn, never()).reassign(any());
    }

    @Test
    @DisplayName("권한과 소속이 있는 관리자는 사유를 남기고 다시 배정한다")
    void grantedAdminReassigns() {
        // given
        CheckInEntity checkIn = pendingCheckIn(9L, RoleType.STAFF);
        enterAsAdmin();
        grant(31L, true);
        UserService users = mock(UserService.class);
        when(users.getUserById(6L)).thenReturn(mock(UserEntity.class));
        when(assigner.candidates("T001", 3L, Set.of())).thenReturn(List.of(6L));
        AssignmentService target = new AssignmentService(checkIns, rejections, histories, treatments,
                users, null, assigner, responsible, notifier, mock(AuditService.class), grants, new com.sleekydz86.domain.user.service.UserMembershipQuery(null, memberships));

        // when
        target.reassign(31L, 1L, 6L, "업무 조정");

        // then
        ArgumentCaptor<CheckInAssignmentHistoryEntity> saved = ArgumentCaptor.forClass(CheckInAssignmentHistoryEntity.class);
        verify(histories).save(saved.capture());
        assertThat(saved.getValue().getReason()).isEqualTo("업무 조정");
        assertThat(saved.getValue().getInttCd()).isEqualTo("T001");
        verify(notifier).notifyAssignment(checkIn);
        verifyNoInteractions(responsible);
    }

    @Test
    @DisplayName("권한이 있는 관리자도 사유 없이는 다시 배정할 수 없다")
    void adminNeedsReason() {
        // given
        CheckInEntity checkIn = pendingCheckIn(9L, RoleType.STAFF);
        enterAsAdmin();
        grant(31L, true);

        // when then
        assertThatThrownBy(() -> service.reassign(31L, 1L, 6L, " ")).isInstanceOf(BusinessException.class);
        verify(checkIn, never()).reassign(any());
    }

    @Test
    @DisplayName("전날부터 남은 배정 대기 환자도 같은 진료과 간호사에게 보인다")
    void carriedOverWaitingPatientIsListed() {
        // given
        UserService users = mock(UserService.class);
        DepartmentEntity same = mock(DepartmentEntity.class);
        when(same.getId()).thenReturn(3L);
        UserEntity nurse = mock(UserEntity.class);
        when(nurse.getId()).thenReturn(21L);
        when(nurse.getRole()).thenReturn(RoleType.NURSE);
        when(nurse.getDepartment()).thenReturn(same);
        when(users.getUserInInstitution(21L)).thenReturn(nurse);
        CheckInEntity checkIn = pendingCheckIn(9L, RoleType.STAFF);
        when(checkIn.getCheckinDay()).thenReturn(LocalDate.now().minusDays(1));
        when(checkIn.getPatientEntity()).thenReturn(mock(com.sleekydz86.domain.patient.entity.PatientEntity.class));
        when(checkIns.findCarriedOver(LocalDate.now(), "T001")).thenReturn(List.of(checkIn));
        AssignmentService target = new AssignmentService(checkIns, rejections, histories, treatments,
                users, mock(com.sleekydz86.domain.user.repository.UserRepository.class), assigner, responsible,
                notifier, mock(AuditService.class), grants, new com.sleekydz86.domain.user.service.UserMembershipQuery(null, memberships));

        // when
        var found = target.findToday(21L);

        // then
        assertThat(found).hasSize(1);
        assertThat(found.get(0).waiting()).isTrue();
        assertThat(found.get(0).checkInDay()).isEqualTo(LocalDate.now().minusDays(1));
    }
}
