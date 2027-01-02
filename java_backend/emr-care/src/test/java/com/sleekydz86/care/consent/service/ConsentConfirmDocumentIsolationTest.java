package com.sleekydz86.care.consent.service;

import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;
import com.sleekydz86.care.consent.entity.ConsentStatus;
import com.sleekydz86.care.consent.entity.ConsentSignatureEntity;
import com.sleekydz86.care.consent.entity.ConsentTemplateEntity;
import com.sleekydz86.care.consent.repository.ConsentInstanceRepository;
import com.sleekydz86.care.consent.repository.ConsentSignatureRepository;
import com.sleekydz86.care.consent.repository.ConsentTemplateRepository;
import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.repository.DocumentVersionRepository;
import com.sleekydz86.care.document.repository.MedicalDocumentRepository;
import com.sleekydz86.care.document.service.DocumentService;
import com.sleekydz86.core.file.storage.DocumentObjectStorage;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConsentConfirmDocumentIsolationTest {

    private static final Long CONSENT_ID = 10L;
    private static final Long USER_ID = 5L;
    private static final byte[] PDF = "%PDF-1.7 consent".getBytes(StandardCharsets.US_ASCII);

    private final Map<String, byte[]> files = new HashMap<>();
    private final Map<Long, MedicalDocumentEntity> documents = new HashMap<>();
    private final AtomicInteger commits = new AtomicInteger();
    private final AtomicInteger rollbacks = new AtomicInteger();
    private ConsentInstanceRepository instanceRepository;
    private ConsentService service;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantId("T001");

        DocumentObjectStorage storage = new DocumentObjectStorage() {
            @Override
            public void delete(String objectKey) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void put(String objectKey, byte[] content, String contentType) {
                files.put(objectKey, content.clone());
            }

            @Override
            public byte[] get(String objectKey) {
                return files.get(objectKey).clone();
            }

            @Override
            public boolean exists(String objectKey) {
                return files.containsKey(objectKey);
            }
        };
        instanceRepository = mock(ConsentInstanceRepository.class);
        MedicalDocumentRepository documentRepository = mock(MedicalDocumentRepository.class);
        when(documentRepository.save(any())).thenAnswer(invocation -> {
            MedicalDocumentEntity document = invocation.getArgument(0);
            ReflectionTestUtils.setField(document, "documentId", 1L);
            documents.put(1L, document);
            return document;
        });
        when(documentRepository.lockForChange(anyLong(), any(), any()))
                .thenAnswer(invocation -> Optional.ofNullable(documents.get(invocation.<Long>getArgument(0)))
                        .filter(document -> document.getInttCd().equals(invocation.getArgument(1))));
        when(documentRepository.lockCurrentVersion(anyLong(), any()))
                .thenAnswer(invocation -> Optional.ofNullable(documents.get(invocation.<Long>getArgument(0)))
                        .filter(document -> document.getInttCd().equals(invocation.getArgument(1)))
                        .map(MedicalDocumentEntity::getCurrentVersion));
        DocumentVersionRepository versionRepository = mock(DocumentVersionRepository.class);
        when(versionRepository.save(any())).thenAnswer(invocation -> invocation.<DocumentVersionEntity>getArgument(0));
        PatientRepository patientRepository = mock(PatientRepository.class);
        PatientEntity patient = mock(PatientEntity.class);
        when(patientRepository.findByPatientNo(100L)).thenReturn(Optional.of(patient));
        when(patientRepository.findByPatientNoAndInttCd(100L, "T001")).thenReturn(Optional.of(patient));
        when(patientRepository.findForNewRecord(100L, "T001")).thenReturn(Optional.of(patient));
        when(patientRepository.findByPatientNoAndInttCd(100L, "T002")).thenReturn(Optional.empty());
        when(patientRepository.findForNewRecord(100L, "T002")).thenReturn(Optional.empty());
        DocumentService documentService = new DocumentService(documentRepository, versionRepository, storage,
                patientRepository, mock(TreatmentRepository.class), mock(AuditService.class), instanceRepository);
        ConsentInstanceEntity consent = mock(ConsentInstanceEntity.class);
        when(consent.getPatientNo()).thenReturn(100L);
        when(consent.getTemplateId()).thenReturn(1L);
        when(consent.getConsentId()).thenReturn(CONSENT_ID);
        when(consent.getCorrectsConsentId()).thenReturn(null);
        when(consent.getStatus()).thenReturn(ConsentStatus.CONFIRMED);
        when(consent.getExplainedBy()).thenReturn(USER_ID);
        when(consent.getExplanationJson()).thenReturn("{\"fields\":{},\"staff\":[]}");
        when(consent.getChecksJson()).thenReturn("{}");
        when(instanceRepository.findById(CONSENT_ID)).thenReturn(Optional.of(consent));
        when(instanceRepository.markConfirmed(anyLong(), anyLong(), any())).thenReturn(1);
        when(instanceRepository.attachDocument(anyLong(), anyLong(), anyInt(), anyString())).thenReturn(1);

        ConsentTemplateEntity template = mock(ConsentTemplateEntity.class);
        when(template.getSectionsJson()).thenReturn("[]");
        when(template.getChecksJson()).thenReturn("[]");
        ConsentTemplateService templateService = mock(ConsentTemplateService.class);
        when(templateService.find(1L)).thenReturn(template);
        ConsentSignatureRepository signatureRepository = mock(ConsentSignatureRepository.class);
        ConsentSignatureEntity signature = mock(ConsentSignatureEntity.class);
        when(signature.getImagePng()).thenReturn(new byte[]{1});
        when(signatureRepository.findByConsentId(CONSENT_ID)).thenReturn(Optional.of(signature));
        ConsentPdfRenderer pdfRenderer = mock(ConsentPdfRenderer.class);
        when(pdfRenderer.render(any())).thenReturn(PDF);
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(anyLong())).thenReturn(Optional.empty());

        PlatformTransactionManager transactionManager = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
                commits.incrementAndGet();
            }

            @Override
            public void rollback(TransactionStatus status) {
                rollbacks.incrementAndGet();
            }
        };
        service = new ConsentService(instanceRepository, signatureRepository, mock(ConsentTemplateRepository.class),
                templateService, pdfRenderer, documentService, patientRepository, mock(TreatmentRepository.class),
                userRepository, mock(com.sleekydz86.domain.institution.service.InstitutionService.class), mock(AuditService.class), new TransactionTemplate(transactionManager));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("같은 기관 환자의 동의서는 확정되고 문서가 연결된다")
    void confirmSucceedsInSameInstitution() {
        // given
        // when
        service.confirm(USER_ID, CONSENT_ID);

        // then
        assertThat(files).hasSize(1);
        assertThat(documents.get(1L).getInttCd()).isEqualTo("T001");
        verify(instanceRepository).attachDocument(anyLong(), anyLong(), anyInt(), anyString());
        verify(instanceRepository, never()).revertConfirm(anyLong());
    }

    @Test
    @DisplayName("다른 기관 환자의 동의서 확정은 상태를 바꾸기 전에 막히고 문서도 파일도 남지 않는다")
    void confirmIsBlockedForOtherInstitutionPatient() {
        // given
        TenantContext.setTenantId("T002");

        // when
        Throwable thrown = catchThrowable(() -> service.confirm(USER_ID, CONSENT_ID));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(instanceRepository, never()).markConfirmed(anyLong(), anyLong(), any());
        verify(instanceRepository, never()).reclaimStaleConfirm(anyLong(), anyLong(), any(), any());
        verify(instanceRepository, never()).attachDocument(anyLong(), anyLong(), anyInt(), anyString());
        assertThat(files).isEmpty();
        assertThat(documents).isEmpty();
    }

    @Test
    @DisplayName("시스템 관리자는 현재 기관이 없어 상태를 바꾸기 전에 동의서 확정이 막힌다")
    void confirmIsBlockedForSystemAdmin() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        Throwable thrown = catchThrowable(() -> service.confirm(USER_ID, CONSENT_ID));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verify(instanceRepository, never()).markConfirmed(anyLong(), anyLong(), any());
        verify(instanceRepository, never()).reclaimStaleConfirm(anyLong(), anyLong(), any(), any());
        assertThat(files).isEmpty();
        assertThat(documents).isEmpty();
    }

    @Test
    @DisplayName("현재 기관이 없는 사용자는 상태를 바꾸기 전에 동의서 확정이 막힌다")
    void confirmIsBlockedWithoutCurrentInstitution() {
        // given
        TenantContext.clear();

        // when
        Throwable thrown = catchThrowable(() -> service.confirm(USER_ID, CONSENT_ID));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verify(instanceRepository, never()).markConfirmed(anyLong(), anyLong(), any());
        verify(instanceRepository, never()).reclaimStaleConfirm(anyLong(), anyLong(), any(), any());
        assertThat(files).isEmpty();
    }

    @Test
    @DisplayName("문서 연결에 실패하면 확정 상태는 되돌려지지만 올라간 파일이 고아로 남는 현재 한계를 확인한다")
    void attachFailureRevertsConfirmButLeavesOrphanFile() {
        // given
        when(instanceRepository.attachDocument(anyLong(), anyLong(), anyInt(), anyString())).thenReturn(0);

        // when
        Throwable thrown = catchThrowable(() -> service.confirm(USER_ID, CONSENT_ID));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(instanceRepository).revertConfirm(CONSENT_ID);
        assertThat(files).hasSize(1);
    }
}
