package com.sleekydz86.domain.patient.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.domain.common.listener.TenantEntityListener;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.dto.PatientSearchRequest;
import com.sleekydz86.domain.patient.dto.PatientUpdateRequest;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.generators.PatientNumberGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PatientServiceTenantTest {

    private static final String HOME = "T001";
    private static final String SYNTHETIC_RRN = "001300-9000007";

    @Mock PatientRepository patientRepository;
    @Mock PatientNumberGenerator patientNumberGenerator;
    @Mock EventPublisher eventPublisher;
    @Mock BlindIndexService blindIndexService;
    @Mock AuditService auditService;
    @InjectMocks PatientService patientService;

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("현재 기관이 없으면 환자 등록은 403 예외이고 번호 발급과 저장을 하지 않는다")
    void registrationWithoutTenantStoresNothing() {
        // given
        TenantContext.setTenantIds(List.of(HOME));

        // when
        Throwable thrown = catchThrowable(() -> patientService.registerPatient(request()));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(patientNumberGenerator);
        verify(patientRepository, never()).persistNew(any());
    }

    @Test
    @DisplayName("등록한 환자에는 요청 값이 아니라 서버가 확인한 현재 기관이 들어간다")
    void registrationStoresVerifiedTenant() {
        // given
        TenantContext.setTenantId(HOME);
        when(patientNumberGenerator.generate()).thenReturn(1L);
        when(patientRepository.persistNew(any())).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        patientService.registerPatient(request());

        // then
        ArgumentCaptor<PatientEntity> saved = ArgumentCaptor.forClass(PatientEntity.class);
        verify(patientRepository).persistNew(saved.capture());
        assertThat(saved.getValue().getInttCd()).isEqualTo(HOME);
    }

    @Test
    @DisplayName("상세 조회는 현재 기관 조건으로 찾고 다른 기관 환자는 없는 환자와 같은 404 이며 감사 기록을 남기지 않는다")
    void detailIsScopedToTenant() {
        // given
        TenantContext.setTenantId(HOME);
        when(patientRepository.findByPatientNoAndInttCd(7L, HOME)).thenReturn(Optional.empty());

        // when
        Throwable thrown = catchThrowable(() -> patientService.readPatientWithAudit(9L, 7L, null));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(patientRepository, never()).findByPatientNo(anyLong());
        verifyNoInteractions(auditService);
    }

    @Test
    @DisplayName("현재 기관이 없으면 상세 목록 이름 검색 조건 검색 최근 환자 수정이 모두 403 이고 저장소를 부르지 않는다")
    void readsWithoutTenantAreForbidden() {
        // given
        Pageable page = PageRequest.of(0, 10);

        // when
        List<Throwable> thrown = List.of(
                catchThrowable(() -> patientService.readPatientWithAudit(9L, 7L, null)),
                catchThrowable(() -> patientService.readAllPatients(9L, page, null)),
                catchThrowable(() -> patientService.readPatientsByName(9L, "합성", null)),
                catchThrowable(() -> patientService.readPatientsByCriteria(9L, new PatientSearchRequest(), null)),
                catchThrowable(() -> patientService.readRecentPatients(9L, 7, null)),
                catchThrowable(() -> patientService.updatePatient(7L, new PatientUpdateRequest())));

        // then
        assertThat(thrown).allSatisfy(error -> assertThat(error).isInstanceOf(ForbiddenException.class));
        verifyNoInteractions(patientRepository, auditService);
    }

    @Test
    @DisplayName("ADMIN 이라도 현재 기관이 없으면 환자 목록은 403 이다")
    void adminWithoutTenantCannotList() {
        // given
        TenantContext.setAdmin(true);

        // when
        Throwable thrown = catchThrowable(() -> patientService.readAllPatients(9L, PageRequest.of(0, 10), null));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(patientRepository);
    }

    @Test
    @DisplayName("목록 이름 검색 조건 검색 최근 환자는 현재 기관 조건 쿼리만 쓴다")
    void listsUseTenantScopedQueries() {
        // given
        TenantContext.setTenantId(HOME);
        Pageable page = PageRequest.of(0, 10);
        Page<PatientEntity> empty = new PageImpl<>(List.of());
        when(patientRepository.findByInttCd(HOME, PageRequest.of(0, 10, Sort.by("patientNo.value")))).thenReturn(empty);
        when(patientRepository.findByPatientNameAndInttCd("합성", HOME)).thenReturn(List.of());
        when(patientRepository.searchPatientsInInstitution(any(), any(), any(), eq(HOME))).thenReturn(List.of());
        when(patientRepository.findRecentPatientsByInttCd(any(), eq(HOME))).thenReturn(List.of());

        // when
        patientService.readAllPatients(9L, page, null);
        patientService.readPatientsByName(9L, "합성", null);
        patientService.readPatientsByCriteria(9L, new PatientSearchRequest(), null);
        patientService.readRecentPatients(9L, 7, null);

        // then
        verify(patientRepository, never()).findAll(any(Pageable.class));
        verify(patientRepository, never()).findByPatientName(any());
        verify(patientRepository, never()).searchPatients(any(), any(), any());
        verify(patientRepository, never()).findRecentPatients(any());
    }

    @Test
    @DisplayName("현재 기관 없이 소속만 있는 요청이 기관 소유 행을 수정하면 저장 직전에 막는다")
    void listenerBlocksUpdateOfOwnedRowWithoutTenant() {
        // given
        TenantContext.setTenantIds(List.of(HOME));
        BaseEntity owned = new BaseEntity() { };
        owned.setInttCd(HOME);

        // when
        Throwable thrown = catchThrowable(() -> new TenantEntityListener().preUpdate(owned));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("기관 값이 없는 공통 기준 행의 수정은 현재 기관이 없어도 막지 않는다")
    void listenerAllowsCommonRowWithoutTenant() {
        // given
        TenantContext.setTenantIds(List.of(HOME));
        BaseEntity common = new BaseEntity() { };

        // when
        Throwable thrown = catchThrowable(() -> new TenantEntityListener().preUpdate(common));

        // then
        assertThat(thrown).isNull();
    }

    private PatientRegisterRequest request() {
        return PatientRegisterRequest.of("합성환자", SYNTHETIC_RRN, "F", LocalDate.of(1988, 2, 2),
                "synthetic-unit@example.com", "010-0000-0009", "N", null);
    }
}
