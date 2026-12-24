package com.sleekydz86.emrclinical;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CheckInCompleteWaitingTest {

    private final CheckInRepository repository = mock(CheckInRepository.class);
    private final CheckInService service = new CheckInService(repository, null, null, null, null, null, null, null, null, null);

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

    private CheckInEntity pending(UserEntity assignee) {
        CheckInEntity checkIn = mock(CheckInEntity.class);
        when(checkIn.getCheckInStatus()).thenReturn(CheckInStatus.PENDING);
        when(checkIn.getUserEntity()).thenReturn(assignee);
        when(repository.findByCheckInIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(checkIn));
        return checkIn;
    }

    @Test
    @DisplayName("거절로 담당 의사가 비어 있는 접수는 완료할 수 없다")
    void waitingCheckInCannotComplete() {
        // given
        CheckInEntity checkIn = pending(null);

        // when then
        assertThatThrownBy(() -> service.completeCheckIn(1L)).isInstanceOf(BusinessException.class);
        verify(checkIn, never()).complete();
    }

    @Test
    @DisplayName("접수 직원만 담당자인 접수는 완료할 수 없다")
    void staffAssigneeCannotComplete() {
        // given
        UserEntity staff = mock(UserEntity.class);
        when(staff.getRole()).thenReturn(RoleType.STAFF);
        CheckInEntity checkIn = pending(staff);

        // when then
        assertThatThrownBy(() -> service.completeCheckIn(1L)).isInstanceOf(BusinessException.class);
        verify(checkIn, never()).complete();
    }
}
