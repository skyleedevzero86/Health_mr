package com.sleekydz86.emrclinical;

import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.entity.DoctorNurseEntity;
import com.sleekydz86.emrclinical.checkin.repository.DoctorNurseRepository;
import com.sleekydz86.emrclinical.checkin.service.AssignmentNotifier;
import com.sleekydz86.emrclinical.checkin.service.ResponsibleNurses;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssignmentNotifierTest {

    private final NotificationPublisher publisher = mock(NotificationPublisher.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DoctorNurseRepository links = mock(DoctorNurseRepository.class);
    private final AssignmentNotifier notifier = new AssignmentNotifier(publisher, new ResponsibleNurses(users, links));

    private UserEntity user(Long id, RoleType role, DepartmentEntity department) {
        UserEntity user = mock(UserEntity.class);
        when(user.getId()).thenReturn(id);
        when(user.getRole()).thenReturn(role);
        when(user.getDepartment()).thenReturn(department);
        return user;
    }

    private DepartmentEntity department(Long id) {
        DepartmentEntity department = mock(DepartmentEntity.class);
        when(department.getId()).thenReturn(id);
        return department;
    }

    private NotificationDraft notifyFor(UserEntity doctor) {
        DepartmentEntity mine = department(3L);
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getInttCd()).thenReturn("T001");
        CheckInEntity checkIn = mock(CheckInEntity.class);
        when(checkIn.getPatientEntity()).thenReturn(patient);
        when(checkIn.getDepartmentEntity()).thenReturn(mine);
        when(checkIn.getUserEntity()).thenReturn(doctor);
        List<UserEntity> staff = new ArrayList<>(List.of(user(21L, RoleType.NURSE, mine),
                user(22L, RoleType.NURSE, department(4L)), user(23L, RoleType.NURSE, mine)));
        if (doctor != null) {
            staff.add(doctor);
        }
        when(users.findActiveByInstitution("T001")).thenReturn(staff);
        notifier.notifyAssignment(checkIn);
        ArgumentCaptor<NotificationDraft> draft = ArgumentCaptor.forClass(NotificationDraft.class);
        verify(publisher).publish(draft.capture());
        return draft.getValue();
    }

    @Test
    @DisplayName("담당 의사와 같은 진료과 간호사에게 알린다")
    void notifiesDoctorAndDepartmentNurses() {
        // given
        UserEntity doctor = user(5L, RoleType.DOCTOR, department(3L));

        // when
        NotificationDraft draft = notifyFor(doctor);

        // then
        assertThat(draft.extraUserIds()).containsExactlyInAnyOrder(5L, 21L, 23L);
    }

    @Test
    @DisplayName("의사가 담당 간호사를 지정했으면 그 간호사에게만 알린다")
    void notifiesOnlyChosenNurse() {
        // given
        UserEntity doctor = user(5L, RoleType.DOCTOR, department(3L));
        when(links.findByInttCdAndDoctorId("T001", 5L)).thenReturn(List.of(new DoctorNurseEntity("T001", 5L, 23L)));

        // when
        NotificationDraft draft = notifyFor(doctor);

        // then
        assertThat(draft.extraUserIds()).containsExactlyInAnyOrder(5L, 23L);
    }

    @Test
    @DisplayName("지정한 간호사가 다른 진료과로 옮겼으면 진료과 간호사에게 알린다")
    void fallsBackWhenChosenNurseLeftDepartment() {
        // given
        UserEntity doctor = user(5L, RoleType.DOCTOR, department(3L));
        when(links.findByInttCdAndDoctorId("T001", 5L)).thenReturn(List.of(new DoctorNurseEntity("T001", 5L, 22L)));

        // when
        NotificationDraft draft = notifyFor(doctor);

        // then
        assertThat(draft.extraUserIds()).containsExactlyInAnyOrder(5L, 21L, 23L);
    }

    @Test
    @DisplayName("담당 의사가 없으면 진료과 간호사에게 대기 환자를 알린다")
    void notifiesNursesWhenWaiting() {
        // given
        UserEntity doctor = null;

        // when
        NotificationDraft draft = notifyFor(doctor);

        // then
        assertThat(draft.extraUserIds()).containsExactly(21L, 23L);
        assertThat(draft.title()).isEqualTo("담당의 대기");
    }
}
