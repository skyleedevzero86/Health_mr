package com.sleekydz86.care.document.service;

import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.repository.DocumentVersionRepository;
import com.sleekydz86.care.document.repository.MedicalDocumentRepository;
import com.sleekydz86.care.document.storage.DocumentObjectStorage;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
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

    @BeforeEach
    void setUp() {
        DocumentObjectStorage storage = new DocumentObjectStorage() {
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
        when(documentRepository.findById(anyLong()))
                .thenAnswer(invocation -> Optional.ofNullable(documents.get(invocation.<Long>getArgument(0))));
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
        when(patientRepository.findByPatientNo(100L)).thenReturn(Optional.of(mock(PatientEntity.class)));
        when(patientRepository.findByPatientNo(999L)).thenReturn(Optional.empty());
        auditService = mock(AuditService.class);
        service = new DocumentService(documentRepository, versionRepository, storage, patientRepository, auditService);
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
}
