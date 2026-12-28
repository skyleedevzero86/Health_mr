package com.sleekydz86.finance.medicalfee.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.medicalfee.api.NonCoveredMedicalFeeApiClient;
import com.sleekydz86.finance.medicalfee.entity.MedicalTypeEntity;
import com.sleekydz86.finance.medicalfee.repository.MedicalTypeRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SharedPriceSyncTest {

    private final MedicalTypeRepository repository = mock(MedicalTypeRepository.class);
    private final MedicalTypeEntity type = MedicalTypeEntity.builder()
            .medicalTypeId(3L).medicalTypeCode("N-1").medicalTypeName("도수 치료").medicalTypeFee(Money.of(1_000L)).build();
    private NonCoveredMedicalFeeSyncService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void outsidePriceIsDifferent() {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn(35_000L);
        InstitutionService institutions = mock(InstitutionService.class);
        when(institutions.getInstitutionEntityByCode(anyString())).thenReturn(mock(InstitutionEntity.class));
        when(repository.findById(3L)).thenReturn(Optional.of(type));
        when(repository.findByMedicalTypeCode("N-1")).thenReturn(Optional.of(type));
        when(repository.findAll()).thenReturn(List.of(type));
        service = new NonCoveredMedicalFeeSyncService(mock(NonCoveredMedicalFeeApiClient.class), repository, institutions, redis);
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("외부 가격이 달라도 세 가지 동기화 모두 모든 병원이 함께 쓰는 수가를 바꾸지 않는다")
    void syncDoesNotOverwriteSharedPrice() {
        // given
        Long before = type.getMedicalTypeFeeValue();

        // when
        service.syncMedicalTypeFeeForCurrentInstitution(3L);
        service.syncMedicalTypeFeeByCode("N-1");
        service.syncAllMedicalTypeFees();

        // then
        assertThat(type.getMedicalTypeFeeValue()).isEqualTo(before);
        verify(repository, never()).save(any());
    }
}
