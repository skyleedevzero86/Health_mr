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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void 같은_기관의_활성_의사는_그대로_지정된다() throws Exception {
        UserEntity doctor = user(RoleType.DOCTOR, AccountStatus.ACTIVE);
        when(userService.getUserInInstitution(5L)).thenReturn(doctor);

        assertSame(doctor, resolve(treatmentService, 5L));
        assertSame(doctor, resolve(prescriptionService, 5L));
    }

    @Test
    void 의사가_아닌_직원을_지정하면_다른_의사로_바꾸지_않고_400이다() throws Exception {
        when(userService.getUserInInstitution(6L)).thenReturn(user(RoleType.NURSE, null));

        assertThrows(BusinessException.class, () -> resolve(treatmentService, 6L));
        assertThrows(BusinessException.class, () -> resolve(prescriptionService, 6L));
        verify(userService, never()).getUsersByRole(RoleType.DOCTOR);
        verify(userService, never()).getUsersByRoleInInstitution(RoleType.DOCTOR);
    }

    @Test
    void 지정하지_않으면_첫_의사로_채우지_않고_400이다() {
        assertThrows(BusinessException.class, () -> resolve(treatmentService, null));
        assertThrows(BusinessException.class, () -> resolve(prescriptionService, null));
    }

    @Test
    void 비활성_계정의_의사는_지정할_수_없다() throws Exception {
        when(userService.getUserInInstitution(7L)).thenReturn(user(RoleType.DOCTOR, AccountStatus.SUSPENDED));

        assertThrows(BusinessException.class, () -> resolve(treatmentService, 7L));
    }

    @Test
    void 다른_기관_의사는_없는_사용자와_같은_404로_막힌다() {
        when(userService.getUserInInstitution(8L)).thenThrow(new NotFoundException("사용자를 찾을 수 없습니다."));

        assertThrows(NotFoundException.class, () -> resolve(prescriptionService, 8L));
    }
}
