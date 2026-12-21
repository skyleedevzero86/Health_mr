package com.sleekydz86.emrclinical;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DiagnosisCertificateReadAuditTest {

    private AuditService auditService;
    private DiagnosisCertificateService service;
    private DiagnosisCertificateEntity certificate;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        service = spy(new DiagnosisCertificateService(null, null, null, null, auditService, null));
        certificate = mock(DiagnosisCertificateEntity.class);
        when(certificate.getCertificateId()).thenReturn(5L);
    }

    @Test
    @DisplayName("진단서 상세를 읽으면 기록이 한 줄 남는다")
    void detailWritesOneRecord() {
        // given
        doReturn(certificate).when(service).findById(5L);

        // when
        DiagnosisCertificateEntity result = service.readById(9L, 5L, "발급 확인");

        // then
        assertThat(result).isSameAs(certificate);
        verify(auditService, times(1)).logRead(9L, "DiagnosisCertificate", "5", "발급 확인");
    }

    @Test
    @DisplayName("진단서 번호로 읽으면 진단서 번호가 아니라 진단서 아이디로 기록이 남는다")
    void numberReadRecordsCertificateId() {
        // given
        doReturn(certificate).when(service).findByCertificateNumber("C-2026-0001");

        // when
        service.readByCertificateNumber(9L, "C-2026-0001", null);

        // then
        verify(auditService, times(1)).logRead(9L, "DiagnosisCertificate", "5", null);
    }

    @Test
    @DisplayName("환자별 진단서를 읽으면 기록이 한 줄 남는다")
    void byPatientWritesOneRecord() {
        // given
        Pageable pageable = PageRequest.of(0, 20);
        Page<DiagnosisCertificateEntity> page = new PageImpl<>(List.of(certificate));
        doReturn(page).when(service).findByPatient(100L, pageable);

        // when
        Page<DiagnosisCertificateEntity> result = service.readByPatient(9L, 100L, pageable, null);

        // then
        assertThat(result).isSameAs(page);
        verify(auditService, times(1)).logRead(9L, "DiagnosisCertificate", "patient:100", null);
    }

    @Test
    @DisplayName("없는 진단서는 예외이고 기록이 남지 않는다")
    void missingCertificateWritesNoRecord() {
        // given
        doThrow(new NotFoundException("진단서를 찾을 수 없습니다: 7")).when(service).findById(7L);

        // when
        Throwable thrown = catchThrowable(() -> service.readById(9L, 7L, null));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("기록을 못 남기면 진단서를 돌려주지 않는다")
    void auditFailureBlocksRead() {
        // given
        doReturn(certificate).when(service).findById(5L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        Throwable thrown = catchThrowable(() -> service.readById(9L, 5L, null));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("의사별 진단서를 읽으면 의사 번호가 기록 대상에 남는다")
    void byDoctorWritesOneRecord() {
        // given
        Pageable pageable = PageRequest.of(0, 20);
        Page<DiagnosisCertificateEntity> page = new PageImpl<>(List.of(certificate));
        doReturn(page).when(service).findByDoctor(3L, pageable);

        // when
        Page<DiagnosisCertificateEntity> result = service.readByDoctor(9L, 3L, pageable, null);

        // then
        assertThat(result).isSameAs(page);
        verify(auditService, times(1)).logRead(9L, "DiagnosisCertificate", "doctor:3", null);
    }
}
