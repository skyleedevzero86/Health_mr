package com.sleekydz86.emrclinical.diagnosis;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.domain.DiagnosisCertificateRevokedEvent;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateNumberIssuer;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateService;
import com.sleekydz86.emrclinical.diagnosis.service.KcdCodeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DiagnosisCertificateRevokeEventTest {

    private DiagnosisCertificateRepository certificateRepository;
    private EventPublisher eventPublisher;
    private DiagnosisCertificateService service;
    private DiagnosisCertificateEntity certificate;

    private final AuditService auditService = mock(AuditService.class);

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantId("T001");
        certificateRepository = mock(DiagnosisCertificateRepository.class);
        eventPublisher = mock(EventPublisher.class);
        service = new DiagnosisCertificateService(certificateRepository, mock(KcdCodeService.class),
                mock(PatientRepository.class), mock(UserRepository.class), auditService,
                mock(DiagnosisCertificateNumberIssuer.class));
        ReflectionTestUtils.setField(service, "eventPublisher", eventPublisher);
        certificate = DiagnosisCertificateEntity.builder().certificateNumber("T001-20261221-0001").build();
        ReflectionTestUtils.setField(certificate, "certificateId", 7L);
        certificate.setInttCd("T001");
        when(certificateRepository.findByIdAndInttCdForUpdate(7L, "T001")).thenReturn(Optional.of(certificate));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("증명서 폐기는 사유가 없으면 거부하고 사유가 있으면 감사 기록을 한 줄 남긴다")
    void revokeRequiresReasonAndLeavesAudit() {
        // given
        String reason = "발급 오류";

        // when
        Throwable missing = org.assertj.core.api.Assertions.catchThrowable(() -> service.revoke(1L, 7L, " "));
        service.revoke(1L, 7L, reason);

        // then
        org.assertj.core.api.Assertions.assertThat(missing)
                .isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        org.mockito.Mockito.verify(auditService, org.mockito.Mockito.times(1)).logAuditRequired(
                1L, "UPDATE", "DiagnosisCertificate", "7", "발급", "폐기 사유 " + reason, null, null);
    }

    @Test
    @DisplayName("진단서를 취소하면 기관과 진단서 번호가 담긴 취소 이벤트가 나간다")
    void revokePublishesEvent() {
        // given
        ArgumentCaptor<DiagnosisCertificateRevokedEvent> captor =
                ArgumentCaptor.forClass(DiagnosisCertificateRevokedEvent.class);

        // when
        service.revoke(1L, 7L, "발급 오류");

        // then
        verify(eventPublisher).publish(captor.capture());
        assertThat(captor.getValue().inttCd()).isEqualTo("T001");
        assertThat(captor.getValue().certificateId()).isEqualTo(7L);
        assertThat(captor.getValue().isCritical()).isTrue();
        assertThat(certificate.getStatus()).isEqualTo(DiagnosisCertificateEntity.CertificateStatus.REVOKED);
    }

    @Test
    @DisplayName("이미 취소된 진단서를 다시 취소해도 예외 없이 끝나고 이벤트는 다시 나가지 않는다")
    void revokeIsIdempotentAndPublishesOnce() {
        // given
        // when
        service.revoke(1L, 7L, "발급 오류");
        service.revoke(1L, 7L, "발급 오류");
        service.revoke(1L, 7L, "발급 오류");

        // then
        verify(eventPublisher, org.mockito.Mockito.times(1)).publish(any());
        assertThat(certificate.getStatus()).isEqualTo(DiagnosisCertificateEntity.CertificateStatus.REVOKED);
    }

    @Test
    @DisplayName("재발급 상태의 진단서도 취소되며 이벤트가 한 번 나간다")
    void revokeReissuedCertificatePublishesOnce() {
        // given
        certificate.reissue();

        // when
        service.revoke(1L, 7L, "발급 오류");

        // then
        verify(eventPublisher, org.mockito.Mockito.times(1)).publish(any());
        assertThat(certificate.getStatus()).isEqualTo(DiagnosisCertificateEntity.CertificateStatus.REVOKED);
    }

    @Test
    @DisplayName("진단서 취소는 현재 기관 조건의 쓰기 잠금 조회만 쓰고 잠금 없는 조회는 쓰지 않는다")
    void revokeUsesWriteLockedLookupOnly() {
        // given
        // when
        service.revoke(1L, 7L, "발급 오류");

        // then
        verify(certificateRepository).findByIdAndInttCdForUpdate(7L, "T001");
        verify(certificateRepository, never()).findByIdAndInttCd(anyLong(), anyString());
    }

    @Test
    @DisplayName("다른 기관 진단서를 취소하려 하면 404이고 이벤트는 나가지 않는다")
    void revokeOtherInstitutionPublishesNothing() {
        // given
        TenantContext.setTenantId("T002");

        // when
        Throwable thrown = catchThrowable(() -> service.revoke(1L, 7L, "발급 오류"));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(eventPublisher, never()).publish(any());
    }

    @Test
    @DisplayName("이벤트 발행기가 없는 환경에서도 진단서 취소는 기존대로 동작한다")
    void revokeWorksWithoutPublisher() {
        // given
        ReflectionTestUtils.setField(service, "eventPublisher", null);

        // when
        service.revoke(1L, 7L, "발급 오류");

        // then
        assertThat(certificate.getStatus()).isEqualTo(DiagnosisCertificateEntity.CertificateStatus.REVOKED);
    }
}
