package com.sleekydz86.emrclinical;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.prescription.api.AdministrativeActionApiClient;
import com.sleekydz86.emrclinical.prescription.api.dto.AdministrativeActionApiResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.AdministrativeActionResponse;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.prescription.service.DrugAdministrativeActionService;
import com.sleekydz86.emrclinical.prescription.service.DrugInfoService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PrescriptionRegistrationResilienceTest {

    @Test
    @DisplayName("행정처분 캐시 조회와 저장이 Redis 장애로 실패해도 원본 API 결과를 돌려준다")
    @SuppressWarnings("unchecked")
    void administrativeActionSurvivesRedisFailure() {
        // given
        AdministrativeActionApiClient apiClient = mock(AdministrativeActionApiClient.class);
        RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        ValueOperations<String, Object> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenThrow(new DataAccessResourceFailureException("redis down"));
        doThrow(new DataAccessResourceFailureException("redis down"))
                .when(valueOperations).set(anyString(), any(), anyLong(), any(TimeUnit.class));
        AdministrativeActionResponse response = mock(AdministrativeActionResponse.class);
        when(response.isSuccess()).thenReturn(true);
        AdministrativeActionApiResponse apiResponse = mock(AdministrativeActionApiResponse.class);
        when(apiResponse.getResponse()).thenReturn(response);
        when(apiClient.getActionsByItemSeq("200000001")).thenReturn(Mono.just(apiResponse));
        DrugAdministrativeActionService service = new DrugAdministrativeActionService(apiClient, redisTemplate);
        ReflectionTestUtils.setField(service, "cacheEnabled", true);
        ReflectionTestUtils.setField(service, "cacheTtl", 60L);
        ReflectionTestUtils.setField(service, "cachePrefix", "drug:admin-action:");

        // when
        AdministrativeActionResponse result = service.checkAdministrativeAction("200000001");

        // then
        assertThat(result).isSameAs(response);
    }

    @Test
    @DisplayName("행정처분 확인이 실패해도 처방은 등록되고 외부 조회는 저장 트랜잭션보다 먼저 끝난다")
    void registrationSucceedsWhenLookupFailsAndLookupRunsBeforeTransaction() {
        // given
        PrescriptionRepository prescriptionRepository = mock(PrescriptionRepository.class);
        TreatmentService treatmentService = mock(TreatmentService.class);
        PatientService patientService = mock(PatientService.class);
        UserService userService = mock(UserService.class);
        DrugInfoService drugInfoService = mock(DrugInfoService.class);
        DrugAdministrativeActionService adminActionService = mock(DrugAdministrativeActionService.class);
        AuditService auditService = mock(AuditService.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        PrescriptionService service = new PrescriptionService(
                prescriptionRepository, treatmentService, patientService, userService,
                drugInfoService, adminActionService, auditService, transactionManager);
        ReflectionTestUtils.setField(service, "drugValidationEnabled", false);
        ReflectionTestUtils.setField(service, "checkAdministrativeActionOnPrescription", true);

        TreatmentEntity treatment = mock(TreatmentEntity.class);
        when(treatment.getTreatmentId()).thenReturn(1L);
        when(treatmentService.getTreatmentById(1L)).thenReturn(treatment);
        when(treatmentService.findStoredPatientNo(1L)).thenReturn(10L);
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientNoValue()).thenReturn(10L);
        when(patientService.getPatientInInstitution(10L)).thenReturn(patient);
        UserEntity doctor = mock(UserEntity.class);
        when(doctor.getRole()).thenReturn(RoleType.DOCTOR);
        when(doctor.getAccountStatus()).thenReturn(com.sleekydz86.domain.user.type.AccountStatus.ACTIVE);
        when(userService.getUserInInstitution(5L)).thenReturn(doctor);
        when(adminActionService.checkAdministrativeAction("200000001"))
                .thenThrow(new DataAccessResourceFailureException("redis down"));
        when(prescriptionRepository.save(any(PrescriptionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PrescriptionItemCreateRequest item = new PrescriptionItemCreateRequest();
        item.setDrugCode("200000001");
        item.setDrugName("test-drug");
        item.setDosage("after meal");
        item.setDose("one");
        item.setFrequency(1);
        item.setDays(1);
        item.setTotalQuantity(1);
        item.setUnit("tablet");
        PrescriptionCreateRequest request = new PrescriptionCreateRequest();
        request.setTreatmentId(1L);
        request.setPatientNo(10L);
        request.setPrescriptionDocId(5L);
        request.setPrescriptionType(PrescriptionType.OUTPATIENT);
        request.setPrescriptionItems(List.of(item));

        // when
        PrescriptionEntity saved = service.registerPrescription(request);

        // then
        assertThat(saved).isNotNull();
        assertThat(saved.getPrescriptionItems()).hasSize(1);
        verify(prescriptionRepository).save(any(PrescriptionEntity.class));
        InOrder order = inOrder(adminActionService, transactionManager);
        order.verify(adminActionService).checkAdministrativeAction("200000001");
        order.verify(transactionManager).getTransaction(any());
    }

    @Test
    @DisplayName("진료와 환자가 맞지 않으면 외부 조회 없이 거절된다")
    void mismatchedPatientIsRejectedBeforeExternalLookup() {
        // given
        TreatmentService treatmentService = mock(TreatmentService.class);
        PatientService patientService = mock(PatientService.class);
        DrugInfoService drugInfoService = mock(DrugInfoService.class);
        DrugAdministrativeActionService adminActionService = mock(DrugAdministrativeActionService.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        PrescriptionService service = new PrescriptionService(
                mock(PrescriptionRepository.class), treatmentService, patientService, mock(UserService.class),
                drugInfoService, adminActionService, mock(AuditService.class), transactionManager);
        ReflectionTestUtils.setField(service, "drugValidationEnabled", true);
        ReflectionTestUtils.setField(service, "checkAdministrativeActionOnPrescription", true);
        TreatmentEntity treatment = mock(TreatmentEntity.class);
        when(treatment.getTreatmentId()).thenReturn(1L);
        when(treatmentService.getTreatmentById(1L)).thenReturn(treatment);
        when(treatmentService.findStoredPatientNo(1L)).thenReturn(10L);
        PatientEntity otherPatient = mock(PatientEntity.class);
        when(otherPatient.getPatientNoValue()).thenReturn(99L);
        when(patientService.getPatientInInstitution(99L)).thenReturn(otherPatient);
        PrescriptionItemCreateRequest item = new PrescriptionItemCreateRequest();
        item.setDrugCode("200000001");
        PrescriptionCreateRequest request = new PrescriptionCreateRequest();
        request.setTreatmentId(1L);
        request.setPatientNo(99L);
        request.setPrescriptionItems(List.of(item));

        // when / then
        assertThatThrownBy(() -> service.registerPrescription(request))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(drugInfoService, adminActionService, transactionManager);
    }
}
