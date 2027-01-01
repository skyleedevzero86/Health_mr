package com.sleekydz86.emrclinical;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.checkin.service.VisitSummaryService;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VisitSummaryServiceTest {

    private final CheckInRepository checkIns = mock(CheckInRepository.class);
    private final ReservationRepository reservations = mock(ReservationRepository.class);
    private final VisitSummaryService service = new VisitSummaryService(checkIns, reservations);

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

    private CheckInEntity checkIn(CheckInStatus status, RoleType assignee) {
        CheckInEntity checkIn = mock(CheckInEntity.class);
        when(checkIn.getCheckInStatus()).thenReturn(status);
        if (assignee != null) {
            UserEntity user = mock(UserEntity.class);
            when(user.getRole()).thenReturn(assignee);
            when(checkIn.getUserEntity()).thenReturn(user);
        }
        return checkIn;
    }

    @Test
    @DisplayName("현재 기관의 오늘 접수를 상태별로 세고 의사가 없는 대기만 배정 대기로 센다")
    void countsByStatus() {
        // given
        LocalDate day = LocalDate.now();
        List<CheckInEntity> rows = List.of(
                checkIn(CheckInStatus.PENDING, null),
                checkIn(CheckInStatus.PENDING, RoleType.STAFF),
                checkIn(CheckInStatus.PENDING, RoleType.DOCTOR),
                checkIn(CheckInStatus.COMPLETED, RoleType.DOCTOR),
                checkIn(CheckInStatus.CANCELLED, null));
        when(checkIns.findByDayAndInttCd(day, "T001")).thenReturn(rows);
        when(reservations.countByPeriodAndInttCd(day.atStartOfDay(), DayEnd.of(day), "T001",
                ReservationStatus.CANCELLED)).thenReturn(7L);

        // when
        var summary = service.today();

        // then
        assertThat(summary.checkIns()).isEqualTo(5);
        assertThat(summary.waitingDoctor()).isEqualTo(2);
        assertThat(summary.completed()).isEqualTo(1);
        assertThat(summary.cancelled()).isEqualTo(1);
        assertThat(summary.reservations()).isEqualTo(7);
    }
}
