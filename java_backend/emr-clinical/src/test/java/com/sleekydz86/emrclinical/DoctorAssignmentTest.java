package com.sleekydz86.emrclinical;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DoctorAssignmentTest {

    @Mock UserService userService;
    @InjectMocks TreatmentService treatmentService;
    @InjectMocks PrescriptionService prescriptionService;

    private Object resolve(Object service, Long userId) throws Exception {
        Method m = service.getClass().getDeclaredMethod("resolveDoctor", Long.class);
        m.setAccessible(true);
        try {
            return m.invoke(service, userId);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception cause) {
                throw cause;
            }
            throw e;
        }
    }

    private UserEntity user(RoleType role, AccountStatus status) {
        UserEntity u = mock(UserEntity.class);
        when(u.getRole()).thenReturn(role);
        if (role == RoleType.DOCTOR) {
            when(u.getAccountStatus()).thenReturn(status);
        }
        return u;
    }

    @Test
    @DisplayName("같은 기관의 활성 의사는 그대로 지정된다")
    void activeDoctorOfSameInstitutionIsAssignedAsIs() throws Exception {
        // given
        UserEntity doctor = user(RoleType.DOCTOR, AccountStatus.ACTIVE);
        when(userService.getUserInInstitution(5L)).thenReturn(doctor);

        // when
        Object resolvedForTreatment = resolve(treatmentService, 5L);
        Object resolvedForPrescription = resolve(prescriptionService, 5L);

        // then
        assertSame(doctor, resolvedForTreatment);
        assertSame(doctor, resolvedForPrescription);
    }

    @Test
    @DisplayName("의사가 아닌 직원을 지정하면 다른 의사로 바꾸지 않고 400이다")
    void assignRejectsNonDoctorWithBadRequestWithoutSubstitutingAnotherDoctor() throws Exception {
        // given
        UserEntity nurse = user(RoleType.NURSE, null);
        when(userService.getUserInInstitution(6L)).thenReturn(nurse);

        // when
        BusinessException treatmentThrown = assertThrows(BusinessException.class, () -> resolve(treatmentService, 6L));
        BusinessException prescriptionThrown = assertThrows(BusinessException.class, () -> resolve(prescriptionService, 6L));

        // then
        assertNotNull(treatmentThrown);
        assertNotNull(prescriptionThrown);
        verify(userService, never()).getUsersByRole(RoleType.DOCTOR);
        verify(userService, never()).getUsersByRoleInInstitution(RoleType.DOCTOR);
    }

    @Test
    @DisplayName("지정하지 않으면 첫 의사로 채우지 않고 400이다")
    void missingDoctorIsRejectedWithBadRequestInsteadOfPickingFirstDoctor() {
        // when
        BusinessException treatmentThrown = assertThrows(BusinessException.class, () -> resolve(treatmentService, null));
        BusinessException prescriptionThrown = assertThrows(BusinessException.class, () -> resolve(prescriptionService, null));

        // then
        assertNotNull(treatmentThrown);
        assertNotNull(prescriptionThrown);
    }

    @Test
    @DisplayName("비활성 계정의 의사는 지정할 수 없다")
    void assignRejectsDoctorWithInactiveAccount() throws Exception {
        // given
        UserEntity suspendedDoctor = user(RoleType.DOCTOR, AccountStatus.SUSPENDED);
        when(userService.getUserInInstitution(7L)).thenReturn(suspendedDoctor);

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> resolve(treatmentService, 7L));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("다른 기관 의사는 없는 사용자와 같은 404로 막힌다")
    void doctorOfOtherInstitutionIsBlockedWithSameNotFoundAsMissingUser() {
        // given
        when(userService.getUserInInstitution(8L)).thenThrow(new NotFoundException("사용자를 찾을 수 없습니다."));

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> resolve(prescriptionService, 8L));

        // then
        assertNotNull(thrown);
    }
}
