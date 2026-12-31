package com.sleekydz86.care.document.service;

import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.repository.DocumentVersionRepository;
import com.sleekydz86.care.document.repository.MedicalDocumentRepository;
import com.sleekydz86.care.document.storage.DocumentObjectStorage;
import com.sleekydz86.care.document.entity.DocumentStatus;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentServiceTest {

    private static final byte[] PDF = "%PDF-1.7 first".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PDF_V2 = "%PDF-1.7 second".getBytes(StandardCharsets.US_ASCII);

    private final Map<String, byte[]> files = new HashMap<>();
    private final Map<Long, MedicalDocumentEntity> documents = new HashMap<>();
    private final List<DocumentVersionEntity> versions = new ArrayList<>();
    private DocumentService service;
    private PatientRepository patientRepository;
    private AuditService auditService;
    private TreatmentRepository treatmentRepository;

    @BeforeEach
    void setUp() {
        DocumentObjectStorage storage = new DocumentObjectStorage() {
            @Override
            public void delete(String objectKey) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void put(String objectKey, byte[] content, String contentType) {
                if (files.containsKey(objectKey)) {
                    throw new BusinessException("덮어쓰기 금지");
                }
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
        MedicalDocumentRepository documentRepository = mock(MedicalDocumentRepository.class);
        when(documentRepository.save(any())).thenAnswer(invocation -> {
            MedicalDocumentEntity document = invocation.getArgument(0);
            ReflectionTestUtils.setField(document, "documentId", 1L);
            documents.put(1L, document);
            return document;
        });
        when(documentRepository.findByDocumentIdAndInttCdAndStatus(anyLong(), any(), any()))
                .thenAnswer(invocation -> Optional.ofNullable(documents.get(invocation.<Long>getArgument(0)))
                        .filter(document -> invocation.getArgument(1).equals(document.getInttCd()))
                        .filter(document -> document.getStatus() == invocation.getArgument(2)));
        when(documentRepository.lockForChange(anyLong(), any(), any()))
                .thenAnswer(invocation -> documentRepository.findByDocumentIdAndInttCdAndStatus(
                        invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
        DocumentVersionRepository versionRepository = mock(DocumentVersionRepository.class);
        when(versionRepository.save(any())).thenAnswer(invocation -> {
            DocumentVersionEntity version = invocation.getArgument(0);
            versions.add(version);
            return version;
        });
        when(versionRepository.findByDocumentAndVersionNo(any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(invocation -> versions.stream()
                        .filter(v -> v.getVersionNo() == invocation.<Integer>getArgument(1))
                        .findFirst());
        patientRepository = mock(PatientRepository.class);
        when(patientRepository.findForNewRecord(100L, "T001")).thenReturn(Optional.of(mock(PatientEntity.class)));
        when(patientRepository.findForNewRecord(999L, "T001")).thenReturn(Optional.empty());
        when(patientRepository.findForNewRecord(100L, "T002")).thenReturn(Optional.empty());
        TenantContext.clear();
        TenantContext.setTenantId("T001");
        auditService = mock(AuditService.class);
        treatmentRepository = mock(TreatmentRepository.class);
        when(treatmentRepository.existsByIdAndInttCdAndPatientNo(7L, "T001", 100L)).thenReturn(true);
        service = new DocumentService(documentRepository, versionRepository, storage, patientRepository,
                treatmentRepository, auditService, mock(com.sleekydz86.care.consent.repository.ConsentInstanceRepository.class));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("올린 파일은 그대로 읽히고 SHA-256 값이 직접 계산한 값과 같다")
    void uploadedFileIsReadBackWithMatchingHash() throws Exception {
        // given
        String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(PDF));

        // when
        DocumentVersionEntity version = service.upload(100L, 7L, "SCAN", "application/pdf", PDF, 5L);
        byte[] read = service.read(9L, 1L, null, null).content();

        // then
        assertThat(version.getSha256()).isEqualTo(expected);
        assertThat(version.getVersionNo()).isEqualTo(1);
        assertThat(read).isEqualTo(PDF);
    }

    @Test
    @DisplayName("다시 올리면 새 버전이 생기고 이전 버전의 파일과 해시가 그대로 남는다")
    void newVersionKeepsPreviousVersionIntact() {
        // given
        DocumentVersionEntity first = service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);

        // when
        DocumentVersionEntity second = service.uploadNewVersion(1L, "application/pdf", PDF_V2, 5L);

        // then
        assertThat(second.getVersionNo()).isEqualTo(2);
        assertThat(second.getObjectKey()).isNotEqualTo(first.getObjectKey());
        assertThat(service.read(9L, 1L, 1, null).content()).isEqualTo(PDF);
        assertThat(service.read(9L, 1L, 2, null).content()).isEqualTo(PDF_V2);
        assertThat(service.read(9L, 1L, null, null).content()).isEqualTo(PDF_V2);
        assertThat(files).hasSize(2);
    }

    @Test
    @DisplayName("저장된 파일이 바뀌면 읽을 때 감지한다")
    void tamperedFileIsDetectedOnRead() {
        // given
        DocumentVersionEntity version = service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        files.put(version.getObjectKey(), "%PDF-1.7 changed".getBytes(StandardCharsets.US_ASCII));

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.read(9L, 1L, 1, null).content());

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining("원본과 다릅니다");
    }

    @Test
    @DisplayName("20MB를 넘는 파일은 거절된다")
    void oversizedFileIsRejected() {
        // given
        byte[] huge = new byte[(int) DocumentFileValidator.MAX_SIZE_BYTES + 1];
        System.arraycopy(PDF, 0, huge, 0, PDF.length);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.upload(100L, null, "SCAN", "application/pdf", huge, 5L));

        // then
        assertThat(thrown).isInstanceOf(ValidationException.class);
        assertThat(files).isEmpty();
    }

    @Test
    @DisplayName("PDF와 TIFF와 JPEG가 아니거나 내용이 종류와 다르면 거절된다")
    void unsupportedOrMismatchedFilesAreRejected() {
        // given
        byte[] text = "hello".getBytes(StandardCharsets.US_ASCII);

        // when and then
        assertThatThrownBy(() -> service.upload(100L, null, "SCAN", "text/plain", text, 5L))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.upload(100L, null, "SCAN", "application/pdf", text, 5L))
                .isInstanceOf(ValidationException.class);
        assertThat(files).isEmpty();
    }

    @Test
    @DisplayName("문서 정보에는 환자 번호만 있고 이름과 주민번호와 연락처 필드가 없다")
    void documentEntitiesHaveNoPersonalFields() {
        // given
        List<String> fieldNames = new ArrayList<>();
        for (Class<?> type : List.of(MedicalDocumentEntity.class, DocumentVersionEntity.class)) {
            for (var field : type.getDeclaredFields()) {
                fieldNames.add(field.getName().toLowerCase());
            }
        }

        // when
        boolean hasPersonal = fieldNames.stream()
                .anyMatch(name -> name.contains("name") && !name.equals("sha256")
                        || name.contains("rrn") || name.contains("tel") || name.contains("phone")
                        || name.contains("email") || name.contains("passport"));

        // then
        assertThat(hasPersonal).isFalse();
        assertThat(fieldNames).contains("patientno");
    }

    @Test
    @DisplayName("없는 환자 번호로는 문서를 올릴 수 없고 파일도 저장되지 않는다")
    void unknownPatientIsRejected() {
        // given
        Long unknownPatientNo = 999L;

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.upload(unknownPatientNo, null, "SCAN", "application/pdf", PDF, 5L));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(files).isEmpty();
        assertThat(documents).isEmpty();
    }

    @Test
    @DisplayName("문서를 읽으면 조회 기록이 한 건 남는다")
    void readWritesOneAuditRecord() {
        // given
        service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);

        // when
        service.read(9L, 1L, null, "외래 진료");

        // then
        verify(auditService, times(1)).logRead(9L, "Document", "1", "외래 진료");
    }

    @Test
    @DisplayName("조회 기록을 못 남기면 문서도 돌려주지 않는다")
    void auditFailureBlocksRead() {
        // given
        service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        doThrow(new IllegalStateException("audit store down")).when(auditService).logRead(any(), any(), any(), any());

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.read(9L, 1L, null, null));

        // then
        assertThat(thrown).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("파일이 바뀐 것을 감지하면 조회 기록도 남기지 않는다")
    void tamperedFileWritesNoAuditRecord() {
        // given
        DocumentVersionEntity version = service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        files.put(version.getObjectKey(), "%PDF-1.7 changed".getBytes(StandardCharsets.US_ASCII));

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.read(9L, 1L, 1, null));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("다른 기관 사용자는 문서를 읽을 수 없고 파일 저장소도 조회되지 않는다")
    void otherInstitutionCannotReadDocument() {
        // given
        service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        TenantContext.setTenantId("T002");

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.read(9L, 1L, null, "확인"));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("다른 기관 사용자는 새 버전을 올릴 수 없고 파일도 저장되지 않는다")
    void otherInstitutionCannotUploadNewVersion() {
        // given
        service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        TenantContext.setTenantId("T002");

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.uploadNewVersion(1L, "application/pdf", PDF_V2, 5L));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(files).hasSize(1);
        assertThat(versions).hasSize(1);
    }

    @Test
    @DisplayName("다른 기관 환자 번호로는 문서를 올릴 수 없다")
    void otherInstitutionPatientIsRejected() {
        // given
        TenantContext.setTenantId("T002");

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(files).isEmpty();
        assertThat(documents).isEmpty();
    }

    @Test
    @DisplayName("현재 기관이 없으면 올리기도 읽기도 막힌다")
    void missingInstitutionBlocksUploadAndRead() {
        // given
        service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        TenantContext.clear();

        // when
        Throwable uploadThrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.upload(100L, null, "SCAN", "application/pdf", PDF_V2, 5L));
        Throwable readThrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.read(9L, 1L, null, null));

        // then
        assertThat(uploadThrown).isInstanceOf(ForbiddenException.class);
        assertThat(readThrown).isInstanceOf(ForbiddenException.class);
        assertThat(files).hasSize(1);
    }

    @Test
    @DisplayName("시스템 관리자도 현재 기관이 없으면 문서 원문을 읽을 수 없다")
    void systemAdminWithoutInstitutionCannotRead() {
        // given
        service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.read(1L, 1L, null, "점검"));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        verify(auditService, never()).logRead(any(), any(), any(), any());
    }

    @Test
    @DisplayName("격리된 문서는 같은 기관 사용자도 읽거나 새 버전을 올릴 수 없다")
    void quarantinedDocumentIsNotAccessible() {
        // given
        service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        ReflectionTestUtils.setField(documents.get(1L), "status", DocumentStatus.QUARANTINED);

        // when
        Throwable readThrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.read(9L, 1L, null, null));
        Throwable versionThrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.uploadNewVersion(1L, "application/pdf", PDF_V2, 5L));

        // then
        assertThat(readThrown).isInstanceOf(NotFoundException.class);
        assertThat(versionThrown).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("기관 정보가 비어 있는 문서는 같은 기관 사용자도 읽을 수 없다")
    void documentWithoutInstitutionIsNotAccessible() {
        // given
        service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);
        ReflectionTestUtils.setField(documents.get(1L), "inttCd", null);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.read(9L, 1L, null, null));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("저장소 파일 위치에 기관 코드가 들어간다")
    void objectKeyContainsInstitution() {
        // given
        // when
        DocumentVersionEntity version = service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);

        // then
        assertThat(version.getObjectKey()).startsWith("documents/T001/100/1/v1-");
    }

    @Test
    @DisplayName("기관 없이 문서 엔티티를 만들 수 없다")
    void entityCannotBeCreatedWithoutInstitution() {
        // given
        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> MedicalDocumentEntity.create(" ", 100L, null, "SCAN", 5L));

        // then
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("같은 기관 같은 환자의 진료를 붙이면 문서가 만들어진다")
    void sameInstitutionAndPatientEncounterIsAccepted() {
        // given
        // when
        DocumentVersionEntity version = service.upload(100L, 7L, "SCAN", "application/pdf", PDF, 5L);

        // then
        assertThat(version.getVersionNo()).isEqualTo(1);
        assertThat(documents.get(1L).getEncounterId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("진료 번호를 붙이지 않아도 기존처럼 문서가 만들어진다")
    void uploadWithoutEncounterKeepsWorking() {
        // given
        // when
        DocumentVersionEntity version = service.upload(100L, null, "SCAN", "application/pdf", PDF, 5L);

        // then
        assertThat(version.getVersionNo()).isEqualTo(1);
        verify(treatmentRepository, never()).existsByIdAndInttCdAndPatientNo(any(), any(), any());
    }

    @Test
    @DisplayName("다른 기관 진료 번호는 404이고 파일도 문서 기록도 남지 않는다")
    void otherInstitutionEncounterIsRejected() {
        // given
        when(treatmentRepository.existsByIdAndInttCdAndPatientNo(8L, "T001", 100L)).thenReturn(false);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.upload(100L, 8L, "SCAN", "application/pdf", PDF, 5L));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(files).isEmpty();
        assertThat(documents).isEmpty();
    }

    @Test
    @DisplayName("다른 환자의 진료 번호는 404이고 파일도 문서 기록도 남지 않는다")
    void otherPatientEncounterIsRejected() {
        // given
        when(treatmentRepository.existsByIdAndInttCdAndPatientNo(9L, "T001", 100L)).thenReturn(false);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.upload(100L, 9L, "SCAN", "application/pdf", PDF, 5L));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(files).isEmpty();
        assertThat(documents).isEmpty();
    }

    @Test
    @DisplayName("존재하지 않는 진료 번호는 404이고 파일도 문서 기록도 남지 않는다")
    void missingEncounterIsRejected() {
        // given
        Long missingEncounter = 99999L;

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> service.upload(100L, missingEncounter, "SCAN", "application/pdf", PDF, 5L));

        // then
        assertThat(thrown).isInstanceOf(NotFoundException.class);
        assertThat(files).isEmpty();
        assertThat(documents).isEmpty();
    }
}
