package com.sleekydz86.finance.parking;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.finance.certfee.CertificateFeeEntity;
import com.sleekydz86.finance.certfee.CertificateFeeRepository;
import com.sleekydz86.finance.certfee.CertificateFeeStatus;
import com.sleekydz86.finance.common.BusinessClock;
import com.sleekydz86.finance.permission.FinancePermissionPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ParkingPassServiceTest {

    private static final String PLATE = "12가3456";
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private ParkingPassRepository passRepository;
    private ParkingIncidentRepository incidentRepository;
    private DiagnosisCertificateRepository certificateRepository;
    private CertificateFeeRepository feeRepository;
    private BlindIndexService blindIndex;
    private AuditService auditService;
    private FinancePermissionPolicy permissionPolicy;
    private DiagnosisCertificateEntity certificate;
    private CertificateFeeEntity fee;
    private ParkingPassService service;

    private BusinessClock clockAt(String utcInstant) {
        return new BusinessClock(Clock.fixed(Instant.parse(utcInstant), ZoneId.of("UTC")), SEOUL);
    }

    private void buildService(BusinessClock clock) {
        service = new ParkingPassService(passRepository, incidentRepository, new com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateQuery(certificateRepository), feeRepository,
                blindIndex, auditService, permissionPolicy, clock);
    }

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantId("T001");
        passRepository = mock(ParkingPassRepository.class);
        incidentRepository = mock(ParkingIncidentRepository.class);
        certificateRepository = mock(DiagnosisCertificateRepository.class);
        feeRepository = mock(CertificateFeeRepository.class);
        blindIndex = new BlindIndexService("test-hmac-key-for-parking-pass");
        auditService = mock(AuditService.class);
        permissionPolicy = mock(FinancePermissionPolicy.class);

        certificate = mock(DiagnosisCertificateEntity.class);
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientNoValue()).thenReturn(100L);
        when(certificate.getPatient()).thenReturn(patient);
        when(certificate.getCertificateNumber()).thenReturn("T001-20261221-0001");
        when(certificate.getStatus()).thenReturn(DiagnosisCertificateEntity.CertificateStatus.ISSUED);
        when(certificateRepository.findByIdAndInttCd(7L, "T001")).thenReturn(Optional.of(certificate));
        when(certificateRepository.findByIdAndInttCdForShare(7L, "T001")).thenReturn(Optional.of(certificate));

        fee = CertificateFeeEntity.bill("T001", "DIAGNOSIS", 7L, "T001-20261221-0001", 100L, 20000L,
                "DEFAULT:20000", 5L, LocalDateTime.of(2026, 12, 21, 13, 0));
        ReflectionTestUtils.setField(fee, "status", CertificateFeeStatus.PAID);
        when(feeRepository.findByCertificate("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.of(fee));
        when(feeRepository.findByCertificateForShare("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.of(fee));

        when(passRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            ParkingPassEntity pass = invocation.getArgument(0);
            ReflectionTestUtils.setField(pass, "passId", 1L);
            return pass;
        });
        buildService(clockAt("2026-12-21T05:00:00Z"));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private ParkingPassEntity pass(ParkingPassStatus status, long version) {
        String hmac = blindIndex.hmacVehicleNo("T001", PLATE);
        ParkingPassEntity pass = ParkingPassEntity.issue("T001", 7L, "T001-20261221-0001", 100L, PLATE, hmac,
                VehicleNumber.mask(PLATE), 120, LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 22).atStartOfDay(),
                "Asia/Seoul", ParkingPassService.DEFAULT_POLICY_VERSION, 5L, LocalDateTime.of(2026, 12, 21, 13, 30));
        ReflectionTestUtils.setField(pass, "passId", 1L);
        ReflectionTestUtils.setField(pass, "status", status);
        ReflectionTestUtils.setField(pass, "version", version);
        when(passRepository.findByIdAndInttCd(1L, "T001")).thenReturn(Optional.of(pass));
        when(passRepository.findByIdAndInttCdForUpdate(1L, "T001")).thenReturn(Optional.of(pass));
        when(passRepository.findCertificateId(1L, "T001")).thenReturn(Optional.of(7L));
        return pass;
    }

    @Test
    @DisplayName("수납이 끝난 진단서로 정상 발급하면 120분 당일 유효 내부 승인 상태이고 외부 정산은 연동 없음이다")
    void issueSucceedsWithDefaultPolicy() {
        // given
        // when
        ParkingPassEntity pass = service.issue(5L, 7L, PLATE);

        // then
        assertThat(pass.getExemptMinutes()).isEqualTo(120);
        assertThat(pass.getPassDate()).isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(pass.getValidUntil()).isEqualTo(LocalDateTime.of(2026, 12, 22, 0, 0));
        assertThat(pass.getZoneId()).isEqualTo("Asia/Seoul");
        assertThat(pass.getStatus()).isEqualTo(ParkingPassStatus.ISSUED);
        assertThat(pass.getSettlementStatus()).isEqualTo("NOT_LINKED");
        assertThat(pass.getVehicleNoMasked()).isEqualTo("12가**56");
        assertThat(pass.getVehicleNoHmac()).isNotEqualTo(PLATE).doesNotContain(PLATE);
    }

    @Test
    @DisplayName("발급 감사 기록에는 차량번호 원문이 남지 않는다")
    void auditNeverContainsPlate() {
        // given
        ArgumentCaptor<Object> after = ArgumentCaptor.forClass(Object.class);

        // when
        service.issue(5L, 7L, PLATE);

        // then
        verify(auditService, atLeastOnce()).logAuditRequired(anyLong(), anyString(), anyString(), anyString(), any(),
                after.capture(), any(), any());
        assertThat(after.getAllValues()).allSatisfy(detail -> assertThat(String.valueOf(detail)).doesNotContain("12가"));
    }

    @Test
    @DisplayName("수수료가 미납이면 발급이 막힌다")
    void unpaidFeeBlocksIssue() {
        // given
        ReflectionTestUtils.setField(fee, "status", CertificateFeeStatus.UNPAID);

        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(passRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("수수료 청구가 없으면 발급이 막힌다")
    void missingFeeBlocksIssue() {
        // given
        when(feeRepository.findByCertificateForShare("T001", "DIAGNOSIS", 7L)).thenReturn(Optional.empty());

        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(passRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("수수료가 정당하게 면제된 경우에는 발급된다")
    void waivedFeeAllowsIssue() {
        // given
        ReflectionTestUtils.setField(fee, "status", CertificateFeeStatus.WAIVED);

        // when
        ParkingPassEntity pass = service.issue(5L, 7L, PLATE);

        // then
        assertThat(pass.getStatus()).isEqualTo(ParkingPassStatus.ISSUED);
    }

    @Test
    @DisplayName("수수료가 취소 또는 환불된 진단서는 발급이 막힌다")
    void cancelledOrRefundedFeeBlocksIssue() {
        // given
        ReflectionTestUtils.setField(fee, "status", CertificateFeeStatus.REFUNDED);

        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("취소된 진단서로는 발급할 수 없다")
    void revokedCertificateBlocksIssue() {
        // given
        when(certificate.getStatus()).thenReturn(DiagnosisCertificateEntity.CertificateStatus.REVOKED);

        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("다른 기관의 진단서와 현재 기관 없음과 시스템 관리자는 발급할 수 없다")
    void otherInstitutionAndMissingInstitutionAreBlocked() {
        // given
        TenantContext.setTenantId("T002");
        Throwable otherThrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));
        TenantContext.clear();
        Throwable noneThrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));
        TenantContext.setAdmin(true);

        // when
        Throwable adminThrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));

        // then
        assertThat(otherThrown).isInstanceOf(NotFoundException.class);
        assertThat(noneThrown).isInstanceOf(ForbiddenException.class);
        assertThat(adminThrown).isInstanceOf(ForbiddenException.class);
        verify(passRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("같은 진단서로 두 번째 발급은 409이다")
    void sameCertificateTwiceIsConflict() {
        // given
        when(passRepository.existsBySourceOnceKey("T001:7")).thenReturn(true);

        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        verify(passRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("같은 환자가 같은 날 다른 진단서로 다시 발급받으면 409이다")
    void samePatientSameDayIsConflict() {
        // given
        when(passRepository.existsByActivePatientDayKey("T001:100:2026-12-21")).thenReturn(true);

        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("공백이나 하이픈이 달라도 같은 차량이면 같은 날 중복 발급이 막힌다")
    void sameVehicleDifferentNotationIsConflict() {
        // given
        String hmac = blindIndex.hmacVehicleNo("T001", "서울12가3456");
        when(passRepository.existsByActiveVehicleDayKey("T001:" + hmac + ":2026-12-21")).thenReturn(true);

        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, "서울 12 가-3456"));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        verify(passRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("동시 요청으로 유일 제약에 걸리면 409이다")
    void concurrentIssueIsConflict() {
        // given
        doThrow(new DataIntegrityViolationException("duplicate")).when(passRepository).saveAndFlush(any());

        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, PLATE));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("차량번호 형식이 틀리면 발급되지 않는다")
    void invalidVehicleNumberBlocksIssue() {
        // given
        // when
        Throwable thrown = catchThrowable(() -> service.issue(5L, 7L, "잘못된번호"));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
        verify(passRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("정상 사용 처리하면 사용 감사가 남는다")
    void useSucceeds() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        when(passRepository.markUsed(eq(1L), eq("T001"), eq(0L), eq(5L), any())).thenReturn(1);

        // when
        service.use(5L, 1L, 0L);

        // then
        verify(passRepository).markUsed(eq(1L), eq("T001"), eq(0L), eq(5L), any());
        verify(auditService).logAuditRequired(eq(5L), eq("PARKING_PASS_USE"), anyString(), anyString(), isNull(),
                anyString(), isNull(), isNull());
    }

    @Test
    @DisplayName("자정 직전 23시 59분 59초에는 사용할 수 있다")
    void useJustBeforeMidnightSucceeds() {
        // given
        buildService(clockAt("2026-12-21T14:59:59Z"));
        pass(ParkingPassStatus.ISSUED, 0L);
        when(passRepository.markUsed(eq(1L), eq("T001"), eq(0L), eq(5L), any())).thenReturn(1);

        // when
        service.use(5L, 1L, 0L);

        // then
        verify(passRepository).markUsed(eq(1L), eq("T001"), eq(0L), eq(5L), any());
        verify(passRepository, never()).expireOne(anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("자정이 지나면 만료 처리되고 사용이 막힌다")
    void useAtMidnightIsExpired() {
        // given
        buildService(clockAt("2026-12-21T15:00:00Z"));
        pass(ParkingPassStatus.ISSUED, 0L);

        // when
        Throwable thrown = catchThrowable(() -> service.use(5L, 1L, 0L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(passRepository).expireOne(eq(1L), eq("T001"), any());
        verify(passRepository, never()).markUsed(anyLong(), anyString(), anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("사용 처리가 만료나 복구 변경을 남길 수 있도록 업무 예외에서 되돌리지 않는다")
    void useDoesNotRollbackOnBusinessException() throws Exception {
        // given
        Method method = ParkingPassService.class.getMethod("use", Long.class, Long.class, Long.class);

        // when
        Transactional transactional = method.getAnnotation(Transactional.class);

        // then
        assertThat(transactional).isNotNull();
        assertThat(transactional.noRollbackFor()).contains(BusinessException.class);
    }

    @Test
    @DisplayName("취소 이벤트가 누락되어도 사용 시점에 진단서 취소를 감지해 막고 면제권을 취소한다")
    void useDetectsRevokedCertificateAndHeals() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        when(certificate.getStatus()).thenReturn(DiagnosisCertificateEntity.CertificateStatus.REVOKED);

        // when
        Throwable thrown = catchThrowable(() -> service.use(5L, 1L, 0L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(passRepository).cancelIssued(eq(1L), eq("T001"), any(), anyString());
        verify(passRepository, never()).markUsed(anyLong(), anyString(), anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("수수료 환불 이벤트가 누락되어도 사용 시점에 감지해 막고 면제권을 취소한다")
    void useDetectsRefundedFeeAndHeals() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        ReflectionTestUtils.setField(fee, "status", CertificateFeeStatus.REFUNDED);

        // when
        Throwable thrown = catchThrowable(() -> service.use(5L, 1L, 0L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(passRepository).cancelIssued(eq(1L), eq("T001"), any(), anyString());
        verify(passRepository, never()).markUsed(anyLong(), anyString(), anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("사용 완료된 면제권은 다시 사용할 수 없다")
    void usedPassCannotBeUsedAgain() {
        // given
        pass(ParkingPassStatus.USED, 1L);

        // when
        Throwable thrown = catchThrowable(() -> service.use(5L, 1L, 1L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(passRepository, never()).markUsed(anyLong(), anyString(), anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("취소되거나 만료된 면제권은 사용할 수 없다")
    void cancelledOrExpiredPassCannotBeUsed() {
        // given
        pass(ParkingPassStatus.CANCELLED, 1L);
        Throwable cancelledThrown = catchThrowable(() -> service.use(5L, 1L, 1L));
        pass(ParkingPassStatus.EXPIRED, 1L);

        // when
        Throwable expiredThrown = catchThrowable(() -> service.use(5L, 1L, 1L));

        // then
        assertThat(cancelledThrown).isInstanceOf(BusinessException.class);
        assertThat(expiredThrown).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("오래된 버전으로 사용하거나 동시에 먼저 사용되면 409이다")
    void staleOrConcurrentUseIsConflict() {
        // given
        pass(ParkingPassStatus.ISSUED, 2L);
        Throwable staleThrown = catchThrowable(() -> service.use(5L, 1L, 0L));
        when(passRepository.markUsed(anyLong(), anyString(), anyLong(), anyLong(), any())).thenReturn(0);

        // when
        Throwable raceThrown = catchThrowable(() -> service.use(5L, 1L, 2L));

        // then
        assertThat(staleThrown).isInstanceOf(DuplicateException.class);
        assertThat(raceThrown).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("다른 기관 면제권은 조회 사용 취소가 404이다")
    void otherInstitutionPassIsNotFound() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        TenantContext.setTenantId("T002");

        // when
        Throwable getThrown = catchThrowable(() -> service.get(1L));
        Throwable useThrown = catchThrowable(() -> service.use(5L, 1L, 0L));
        Throwable cancelThrown = catchThrowable(() -> service.cancel(5L, 1L, 0L, "사유"));

        // then
        assertThat(getThrown).isInstanceOf(NotFoundException.class);
        assertThat(useThrown).isInstanceOf(NotFoundException.class);
        assertThat(cancelThrown).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("직원이 취소하면 사유와 감사가 남고 오래된 버전이면 409이다")
    void cancelRequiresReasonAndVersion() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        when(passRepository.cancel(eq(1L), eq("T001"), eq(0L), eq(5L), any(), eq("차량 변경"))).thenReturn(1);
        Throwable noReason = catchThrowable(() -> service.cancel(5L, 1L, 0L, " "));

        // when
        service.cancel(5L, 1L, 0L, "차량 변경");
        Throwable stale = catchThrowable(() -> service.cancel(5L, 1L, 9L, "차량 변경"));

        // then
        assertThat(noReason).isInstanceOf(ValidationException.class);
        assertThat(stale).isInstanceOf(DuplicateException.class);
        verify(auditService).logAuditRequired(eq(5L), eq("PARKING_PASS_CANCEL"), anyString(), anyString(), isNull(),
                anyString(), isNull(), isNull());
    }

    @Test
    @DisplayName("사용 전 면제권의 차량번호를 정정하면 새 번호로 바뀌고 감사에 원문이 남지 않는다")
    void correctVehicleSucceeds() {
        // given
        ParkingPassEntity pass = pass(ParkingPassStatus.ISSUED, 0L);
        ArgumentCaptor<Object> after = ArgumentCaptor.forClass(Object.class);

        // when
        service.correctVehicle(5L, 1L, 0L, "34나5678", "오타");

        // then
        assertThat(pass.getVehicleNoMasked()).isEqualTo("34나**78");
        assertThat(pass.getVehicleNoEnc()).isEqualTo("34나5678");
        assertThat(pass.getVersion()).isEqualTo(1L);
        assertThat(pass.getActiveVehicleDayKey()).contains(blindIndex.hmacVehicleNo("T001", "34나5678"));
        verify(auditService).logAuditRequired(eq(5L), eq("PARKING_PASS_VEHICLE_CORRECT"), anyString(), anyString(),
                isNull(), after.capture(), isNull(), isNull());
        assertThat(String.valueOf(after.getValue())).doesNotContain("34나").doesNotContain("12가");
    }

    @Test
    @DisplayName("차량번호 정정이 같은 날 다른 면제권과 겹치면 409이다")
    void correctVehicleDuplicateIsConflict() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        String hmac = blindIndex.hmacVehicleNo("T001", "34나5678");
        when(passRepository.existsByActiveVehicleDayKey("T001:" + hmac + ":2026-12-21")).thenReturn(true);

        // when
        Throwable thrown = catchThrowable(() -> service.correctVehicle(5L, 1L, 0L, "34나5678", "오타"));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
    }

    @Test
    @DisplayName("사용했거나 취소된 면제권과 같은 번호와 형식 오류의 정정은 거절한다")
    void correctVehicleInvalidCasesAreRejected() {
        // given
        pass(ParkingPassStatus.USED, 1L);
        Throwable usedThrown = catchThrowable(() -> service.correctVehicle(5L, 1L, 1L, "34나5678", "오타"));
        pass(ParkingPassStatus.ISSUED, 0L);

        // when
        Throwable sameThrown = catchThrowable(() -> service.correctVehicle(5L, 1L, 0L, "12 가 3456", "오타"));
        Throwable formatThrown = catchThrowable(() -> service.correctVehicle(5L, 1L, 0L, "엉터리", "오타"));

        // then
        assertThat(usedThrown).isInstanceOf(BusinessException.class);
        assertThat(sameThrown).isInstanceOf(ValidationException.class);
        assertThat(formatThrown).isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("차량번호 원문 조회는 사유가 필요하고 조회 감사가 남는다")
    void viewVehicleRequiresReasonAndAudits() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        when(permissionPolicy.canViewVehicleNumber(5L)).thenReturn(true);
        Throwable noReason = catchThrowable(() -> service.viewVehicle(5L, 1L, " "));

        // when
        String plate = service.viewVehicle(5L, 1L, "창구 확인");

        // then
        assertThat(noReason).isInstanceOf(ValidationException.class);
        assertThat(plate).isEqualTo(PLATE);
        verify(auditService).logRead(5L, "ParkingPassVehicle", "1", "창구 확인");
    }

    @Test
    @DisplayName("파기된 차량번호는 원문 조회가 거절되고 가린 값은 남는다")
    void purgedVehicleCannotBeViewed() {
        // given
        ParkingPassEntity pass = pass(ParkingPassStatus.USED, 1L);
        when(permissionPolicy.canViewVehicleNumber(5L)).thenReturn(true);
        pass.purgeVehicle(LocalDateTime.of(2027, 1, 30, 3, 0));

        // when
        Throwable thrown = catchThrowable(() -> service.viewVehicle(5L, 1L, "확인"));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        assertThat(pass.getVehicleNoMasked()).isEqualTo("12가**56");
    }

    @Test
    @DisplayName("보존 기간이 지난 면제권은 원문 암호문과 색인과 날짜 키가 파기된다")
    void purgeClearsVehicleData() {
        // given
        ParkingPassEntity pass = pass(ParkingPassStatus.USED, 1L);
        when(passRepository.findPurgeCandidates(any(), any())).thenReturn(List.of(pass));

        // when
        int purged = service.purgeVehicles(LocalDateTime.of(2027, 1, 30, 3, 0), 30, 100);

        // then
        assertThat(purged).isEqualTo(1);
        assertThat(pass.getVehicleNoEnc()).isNull();
        assertThat(pass.getVehicleNoHmac()).isNull();
        assertThat(pass.getActiveVehicleDayKey()).isNull();
        assertThat(pass.getActivePatientDayKey()).isNull();
        assertThat(pass.getVehiclePurgedAt()).isNotNull();
    }

    @Test
    @DisplayName("진단서가 취소되면 미사용 면제권은 취소하고 사용 완료 면제권은 바꾸지 않고 이상 기록을 남긴다")
    void certificateRevokedCancelsUnusedAndRecordsIncidentForUsed() {
        // given
        ParkingPassEntity issued = pass(ParkingPassStatus.ISSUED, 0L);
        ParkingPassEntity used = pass(ParkingPassStatus.USED, 1L);
        ReflectionTestUtils.setField(used, "passId", 2L);
        when(passRepository.findByCertificateForUpdate("T001", 7L)).thenReturn(List.of(issued, used));
        when(passRepository.cancelIssued(eq(1L), eq("T001"), any(), anyString())).thenReturn(1);

        // when
        int cancelled = service.onCertificateRevoked("T001", 7L);

        // then
        assertThat(cancelled).isEqualTo(1);
        verify(passRepository, never()).cancelIssued(eq(2L), anyString(), any(), anyString());
        verify(incidentRepository).save(any(ParkingIncidentEntity.class));
        assertThat(used.getStatus()).isEqualTo(ParkingPassStatus.USED);
    }

    @Test
    @DisplayName("같은 이상 기록은 두 번 남기지 않는다")
    void incidentIsRecordedOnce() {
        // given
        ParkingPassEntity used = pass(ParkingPassStatus.USED, 1L);
        when(passRepository.findByCertificateForUpdate("T001", 7L)).thenReturn(List.of(used));
        when(incidentRepository.existsByPassIdAndIncidentType(1L, ParkingIncidentEntity.FEE_CLOSED_AFTER_USE))
                .thenReturn(true);

        // when
        service.onFeeClosed("T001", 7L, "환불");

        // then
        verify(incidentRepository, never()).save(any());
    }

    @Test
    @DisplayName("대조 작업은 만료분을 만료로 바꾸고 취소된 진단서나 환불된 수수료의 면제권을 취소한다")
    void reconcileCancelsMismatchedPasses() {
        // given
        ParkingPassEntity issued = pass(ParkingPassStatus.ISSUED, 0L);
        when(passRepository.findIssued("T001")).thenReturn(List.of(issued));
        ReflectionTestUtils.setField(fee, "status", CertificateFeeStatus.REFUNDED);
        when(passRepository.cancelIssued(eq(1L), eq("T001"), any(), anyString())).thenReturn(1);

        // when
        ParkingPassService.ReconcileResult result = service.reconcile("T001");

        // then
        assertThat(result.expired()).isEqualTo(0);
        assertThat(result.cancelled()).isEqualTo(1);
        verify(auditService, times(1)).logAuditRequired(eq(0L), eq("PARKING_PASS_AUTO_CANCEL"), anyString(), eq("1"),
                isNull(), any(), isNull(), isNull());
    }

    @Test
    @DisplayName("대조 작업이 만료 처리하면 시스템 감사가 남고 두 번째 실행에서는 변경이 없어 감사가 중복되지 않는다")
    void reconcileExpiryAuditIsNotDuplicated() {
        // given
        buildService(clockAt("2026-12-21T15:00:00Z"));
        ParkingPassEntity issued = pass(ParkingPassStatus.ISSUED, 0L);
        when(passRepository.findIssued("T001")).thenReturn(List.of(issued));
        when(passRepository.expireOne(eq(1L), eq("T001"), any())).thenReturn(1, 0);

        // when
        ParkingPassService.ReconcileResult first = service.reconcile("T001");
        ParkingPassService.ReconcileResult second = service.reconcile("T001");

        // then
        assertThat(first.expired()).isEqualTo(1);
        assertThat(second.expired()).isEqualTo(0);
        verify(auditService, times(1)).logAuditRequired(eq(0L), eq("PARKING_PASS_AUTO_EXPIRE"), anyString(), eq("1"),
                isNull(), any(), isNull(), isNull());
    }

    @Test
    @DisplayName("사용 시도 중 자동 만료가 실제로 성공했을 때만 시스템 감사가 남는다")
    void useAutoExpireAuditOnlyWhenUpdated() {
        // given
        buildService(clockAt("2026-12-21T15:00:00Z"));
        pass(ParkingPassStatus.ISSUED, 0L);
        when(passRepository.expireOne(eq(1L), eq("T001"), any())).thenReturn(0);

        // when
        catchThrowable(() -> service.use(5L, 1L, 0L));

        // then
        verify(auditService, never()).logAuditRequired(eq(0L), eq("PARKING_PASS_AUTO_EXPIRE"), anyString(), anyString(),
                any(), any(), any(), any());
    }

    @Test
    @DisplayName("응답은 차량번호 원문 필드가 없고 외부 정산 미연동 문구가 있다")
    void responseHasNoRawVehicleAndStatesNotLinked() {
        // given
        ParkingPassEntity pass = pass(ParkingPassStatus.ISSUED, 0L);

        // when
        ParkingPassDtos.PassResponse response = ParkingPassDtos.PassResponse.of(pass);

        // then
        assertThat(response.vehicleNoMasked()).isEqualTo("12가**56");
        assertThat(response.settlementStatus()).isEqualTo("NOT_LINKED");
        assertThat(response.settlementNote()).contains("외부 주차 시스템과 연결되지 않아");
        assertThat(ParkingPassDtos.PassResponse.class.getRecordComponents())
                .noneMatch(component -> component.getName().toLowerCase().contains("enc")
                        || component.getName().equals("vehicleNo"));
    }

    @Test
    @DisplayName("면제권 컨트롤러의 모든 요청은 원무 역할인 STAFF 만 허용한다")
    void controllerAllowsOnlyStaff() {
        // given
        List<Method> handlers = java.util.Arrays.stream(ParkingPassController.class.getDeclaredMethods())
                .filter(method -> java.lang.reflect.Modifier.isPublic(method.getModifiers())).toList();

        // when
        List<String[]> roles = handlers.stream().map(method -> method.getAnnotation(AuthRole.class))
                .map(annotation -> annotation == null ? new String[0] : annotation.value()).toList();

        // then
        assertThat(handlers).isNotEmpty();
        assertThat(roles).allSatisfy(value -> assertThat(value).containsExactly("STAFF"));
    }

    @Test
    @DisplayName("권한 체계 도입 전에는 차량번호 원문 조회가 막히고 감사도 남지 않는다")
    void viewVehicleIsBlockedByDefault() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        when(permissionPolicy.canViewVehicleNumber(5L)).thenReturn(false);

        // when
        Throwable thrown = catchThrowable(() -> service.viewVehicle(5L, 1L, "창구 확인"));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verify(auditService, never()).logRead(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("원문 조회는 읽기 전용 트랜잭션이 아니어야 조회 감사를 저장할 수 있다")
    void viewVehicleIsNotReadOnlyTransaction() throws Exception {
        // given
        Method method = ParkingPassService.class.getMethod("viewVehicle", Long.class, Long.class, String.class);

        // when
        Transactional transactional = method.getAnnotation(Transactional.class);

        // then
        assertThat(transactional).isNotNull();
        assertThat(transactional.readOnly()).isFalse();
    }

    @Test
    @DisplayName("사용 처리는 면제권 전체를 읽기 전에 진단서 수수료 면제권 순서로 잠근다")
    void useLocksCertificateThenFeeThenPassWithoutPriorEntityRead() {
        // given
        pass(ParkingPassStatus.ISSUED, 0L);
        when(passRepository.markUsed(eq(1L), eq("T001"), eq(0L), eq(5L), any())).thenReturn(1);
        org.mockito.InOrder order = inOrder(passRepository, certificateRepository, feeRepository);

        // when
        service.use(5L, 1L, 0L);

        // then
        order.verify(passRepository).findCertificateId(1L, "T001");
        order.verify(certificateRepository).findByIdAndInttCdForShare(7L, "T001");
        order.verify(feeRepository).findByCertificateForShare("T001", "DIAGNOSIS", 7L);
        order.verify(passRepository).findByIdAndInttCdForUpdate(1L, "T001");
    }

    @Test
    @DisplayName("발급은 진단서와 수수료를 공유 잠금으로 읽어 취소와의 경쟁에서 오래된 값을 보지 않는다")
    void issueReadsCertificateAndFeeWithSharedLock() {
        // given
        // when
        service.issue(5L, 7L, PLATE);

        // then
        verify(certificateRepository).findByIdAndInttCdForShare(7L, "T001");
        verify(feeRepository).findByCertificateForShare("T001", "DIAGNOSIS", 7L);
        verify(certificateRepository, never()).findByIdAndInttCd(anyLong(), anyString());
    }
}
