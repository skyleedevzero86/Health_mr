package com.sleekydz86.emrclinical;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.checkin.service.AvailableDoctorSource;
import com.sleekydz86.emrclinical.checkin.service.DoctorAssigner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DoctorAssignerTest {

    private final AvailableDoctorSource source = mock(AvailableDoctorSource.class);
    private DoctorAssigner assigner;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<AvailableDoctorSource> sources = mock(ObjectProvider.class);
        when(sources.getIfAvailable()).thenReturn(source);
        assigner = new DoctorAssigner(sources);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("다시 배정 후보에서 거절한 의사는 뺀다")
    void excludesRejectorsFromCandidates() {
        // given
        when(source.availableDoctorIds("T001", 3L)).thenReturn(List.of(11L, 12L));

        // when
        List<Long> candidates = assigner.candidates("T001", 3L, Set.of(11L));

        // then
        assertThat(candidates).containsExactly(12L);
    }

    @Test
    @DisplayName("담당의를 정하지 않으면 업무 대기 중인 의사 가운데 배정한다")
    void picksAmongAvailableDoctors() {
        // given
        when(source.availableDoctorIds("T001", 3L)).thenReturn(List.of(11L, 12L));

        // when
        Long assigned = assigner.resolve(null, 3L, 9L);

        // then
        assertThat(assigned).isIn(11L, 12L);
    }

    @Test
    @DisplayName("담당의를 정하면 그대로 두고 대기 의사가 없으면 접수한 직원을 둔다")
    void keepsRequestedOrFallsBack() {
        // given
        when(source.availableDoctorIds("T001", 3L)).thenReturn(List.of());

        // when
        Long fallback = assigner.resolve(null, 3L, 9L);
        TenantContext.clear();
        Long requested = assigner.resolve(7L, 3L, 9L);

        // then
        assertThat(fallback).isEqualTo(9L);
        assertThat(requested).isEqualTo(7L);
    }
}
