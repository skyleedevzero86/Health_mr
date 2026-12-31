package com.sleekydz86.support.examination;

import com.sleekydz86.core.audit.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import java.util.List;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.equipment.entity.EquipmentEntity;
import com.sleekydz86.support.equipment.repository.EquipmentRepository;
import com.sleekydz86.support.examination.dto.ExaminationUpdateRequest;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import com.sleekydz86.support.examination.service.ExaminationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExaminationUpdateTest {

    private final ExaminationRepository examinations = mock(ExaminationRepository.class);
    private final ExaminationService service = new ExaminationService(examinations, mock(EquipmentRepository.class), mock(AuditService.class));

    @BeforeEach
    void enterInstitution() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void leaveInstitution() {
        TenantContext.clear();
    }

    private ExaminationEntity stored() {
        ExaminationEntity entity = ExaminationEntity.builder()
                .examinationId(1L)
                .equipmentEntity(mock(EquipmentEntity.class))
                .examinationName("혈액 검사")
                .examinationType("혈액")
                .examinationLocation("2층")
                .examinationPrice(1000L)
                .build();
        entity.setInttCd("T001");
        when(examinations.findByExaminationId(1L)).thenReturn(Optional.of(entity));
        return entity;
    }

    @Test
    @DisplayName("장비 해제를 요청하면 연결만 끊고 기관 코드는 유지한다")
    void clearsEquipmentAndKeepsInstitution() {
        // given
        ExaminationEntity entity = stored();
        var request = new ExaminationUpdateRequest(null, null, null, null, null, null, true, null, null, null);

        // when
        service.updateExamination(1L, request);

        // then
        assertThat(entity.getEquipmentEntity()).isNull();
        assertThat(entity.getInttCd()).isEqualTo("T001");
        verify(examinations).save(entity);
    }

    @Test
    @DisplayName("해제 요청이 없으면 장비 연결을 유지하고 보낸 값만 바꾼다")
    void keepsEquipmentWithoutRequest() {
        // given
        ExaminationEntity entity = stored();
        var request = new ExaminationUpdateRequest(null, "소변 검사", null, null, null, "2000", null, null, null, null);

        // when
        service.updateExamination(1L, request);

        // then
        assertThat(entity.getEquipmentEntity()).isNotNull();
        assertThat(entity.getExaminationName()).isEqualTo("소변 검사");
        assertThat(entity.getExaminationPrice()).isEqualTo(2000L);
        assertThat(entity.getInttCd()).isEqualTo("T001");
    }
}
