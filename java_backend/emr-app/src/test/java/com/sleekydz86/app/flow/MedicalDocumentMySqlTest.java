package com.sleekydz86.app.flow;

import com.sleekydz86.care.consent.repository.ConsentInstanceRepository;
import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.service.DocumentContent;
import com.sleekydz86.care.document.service.DocumentService;
import com.sleekydz86.core.file.storage.DocumentObjectStorage;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.tenant.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class MedicalDocumentMySqlTest extends ConsistencyMySqlTestSupport {

    private static final byte[] FIRST = "%PDF-1.7 첫 번째 의뢰서".getBytes(StandardCharsets.UTF_8);
    private static final byte[] SECOND = "%PDF-1.7 두 번째 의뢰서".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private DocumentService documentService;
    @Autowired
    private ConsentInstanceRepository consents;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private EntityManagerFactory factory;

    private DocumentObjectStorage storage;

    DocumentObjectStorage storage() throws Exception {
        Map<String, byte[]> files = new ConcurrentHashMap<>();
        return new DocumentObjectStorage() {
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

            @Override
            public void delete(String objectKey) {
                files.remove(objectKey);
            }
        };
    }

    @BeforeEach
    void connectStorage() throws Exception {
        storage = storage();
        doAnswer(call -> {
            storage.put(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(documentObjectStorage).put(anyString(), any(), anyString());
        when(documentObjectStorage.get(anyString())).thenAnswer(call -> storage.get(call.getArgument(0)));
        doAnswer(call -> {
            storage.delete(call.getArgument(0));
            return null;
        }).when(documentObjectStorage).delete(anyString());
    }

    @Test
    @DisplayName("올린 문서는 해시와 함께 저장되어 그대로 읽히고 새 버전을 올려도 앞 버전이 남으며 목록에는 우리 병원 문서만 나온다")
    void uploadReadAndList() throws Exception {
        // given
        Long patientNo = patient();
        Long referral = documentService.upload(patientNo, null, "REFERRAL", "application/pdf", FIRST, doctor()).getDocument().getDocumentId();
        Long consent = documentService.upload(patientNo, null, "CONSENT", "application/pdf", FIRST, doctor()).getDocument().getDocumentId();

        // when
        DocumentVersionEntity next = documentService.uploadNewVersion(referral, "application/pdf", SECOND, doctor());
        DocumentContent old = documentService.read(doctor(), referral, 1, null);
        DocumentContent latest = documentService.read(doctor(), referral, null, null);
        List<MedicalDocumentEntity> listed = documentService.list(doctor(), patientNo, PageRequest.of(0, 20)).getContent();
        Long reader = doctor();
        enter(OTHER);
        Throwable otherList = catchThrowable(() -> documentService.list(reader, patientNo, PageRequest.of(0, 20)));
        Throwable otherDiscard = catchThrowable(() -> documentService.discard(reader, referral, "잘못 올림"));
        enter(HOME);

        // then
        assertThat(old.content()).isEqualTo(FIRST);
        assertThat(latest.content()).isEqualTo(SECOND);
        assertThat(next.getSha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(SECOND)));
        assertThat(listed).extracting(MedicalDocumentEntity::getDocumentId).containsExactly(consent, referral);
        assertThat(listed.get(1).getCurrentVersion()).isEqualTo(2);
        assertThat(otherList).isInstanceOf(NotFoundException.class);
        assertThat(otherDiscard).isInstanceOf(NotFoundException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'DocumentList' AND entity_id = ?", Integer.class,
                String.valueOf(patientNo))).isEqualTo(1);
    }

    @Test
    @DisplayName("폐기한 문서는 목록과 읽기와 새 버전에서 빠지지만 파일과 버전 기록은 남고 폐기한 사람과 사유가 감사 기록에 남는다")
    void discardKeepsFileAndRecord() {
        // given
        Long patientNo = patient();
        DocumentVersionEntity version = documentService.upload(patientNo, null, "REFERRAL", "application/pdf", FIRST, doctor());
        Long documentId = version.getDocument().getDocumentId();

        // when
        documentService.discard(doctor(), documentId, "다른 환자 문서를 올림");

        // then
        assertThat(documentService.list(doctor(), patientNo, PageRequest.of(0, 20)).getContent()).isEmpty();
        assertThat(catchThrowable(() -> documentService.read(doctor(), documentId, null, null))).isInstanceOf(NotFoundException.class);
        assertThat(catchThrowable(() -> documentService.uploadNewVersion(documentId, "application/pdf", SECOND, doctor())))
                .isInstanceOf(NotFoundException.class);
        assertThat(catchThrowable(() -> documentService.discard(doctor(), documentId, "다시"))).isInstanceOf(NotFoundException.class);
        assertThat(storage.get(version.getObjectKey())).isEqualTo(FIRST);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM document_versions WHERE document_id = ?", Integer.class, documentId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT CONCAT(user_id, '|', after_data) FROM audit_log WHERE action_type = 'DOCUMENT_DISCARD' AND entity_id = ?",
                String.class, String.valueOf(documentId))).startsWith(doctor() + "|").contains("다른 환자 문서를 올림");
    }

    @Test
    @DisplayName("폐기와 새 버전 올리기가 겹치면 뒤에 온 쪽이 기다렸다가 폐기를 되살리지 않는다")
    void discardIsNotUndoneByNewVersion() throws Exception {
        // given
        Long patientNo = patient();
        Long user = doctor();
        Long first = documentService.upload(patientNo, null, "REFERRAL", "application/pdf", FIRST, user).getDocument().getDocumentId();
        Long second = documentService.upload(patientNo, null, "REFERRAL", "application/pdf", FIRST, user).getDocument().getDocumentId();

        // when
        Throwable versionAfterDiscard = whileOpen(() -> documentService.discard(user, first, "잘못 올림"),
                () -> documentService.uploadNewVersion(first, "application/pdf", SECOND, user));
        Throwable discardAfterVersion = whileOpen(() -> documentService.uploadNewVersion(second, "application/pdf", SECOND, user),
                () -> documentService.discard(user, second, "잘못 올림"));

        // then
        assertThat(versionAfterDiscard).isInstanceOf(NotFoundException.class);
        assertThat(discardAfterVersion).isNull();
        assertThat(jdbc.queryForList("SELECT CONCAT(status, '|', current_version) FROM medical_documents ORDER BY document_id", String.class))
                .containsExactly("DISCARDED|1", "DISCARDED|2");
    }

    @Test
    @DisplayName("확정한 동의서의 문서는 폐기할 수 없고 확정 도중에 폐기되면 연결하는 쪽이 멈추며 연결하는 동안 온 폐기는 기다렸다가 거절된다")
    void consentDocumentCannotBeDiscarded() throws Exception {
        // given
        Long patientNo = patient();
        Long documentId = documentService.upload(patientNo, null, "CONSENT", "application/pdf", FIRST, doctor()).getDocument().getDocumentId();
        Long unfinished = documentService.upload(patientNo, null, "CONSENT", "application/pdf", FIRST, doctor()).getDocument().getDocumentId();
        jdbc.execute("SET FOREIGN_KEY_CHECKS = 1");
        jdbc.update("INSERT INTO consent_templates (template_code, version_no, title, body_text, sections_json, checks_json, status, created_by, created_at) "
                + "VALUES ('SURGERY', 1, '수술 동의서', '수술 안내', '[]', '[]', 'PUBLISHED', ?, NOW(6))", doctor());
        jdbc.update("INSERT INTO consent_instances (template_id, template_code, template_version, patient_no, status, issued_by, issued_at, document_id, document_version) "
                + "SELECT MAX(template_id), 'SURGERY', 1, ?, 'CONFIRMED', ?, NOW(6), ?, 1 FROM consent_templates", patientNo, doctor(), documentId);
        Long user = doctor();
        Long confirming = documentService.upload(patientNo, null, "CONSENT", "application/pdf", FIRST, user).getDocument().getDocumentId();
        jdbc.update("INSERT INTO consent_instances (template_id, template_code, template_version, patient_no, status, issued_by, issued_at) "
                + "SELECT MAX(template_id), 'SURGERY', 1, ?, 'CONFIRMED', ?, NOW(6) FROM consent_templates", patientNo, user);
        Long consentId = jdbc.queryForObject("SELECT MAX(consent_id) FROM consent_instances", Long.class);

        Long mixed = documentService.upload(patientNo, null, "CONSENT_FORM", "application/pdf", FIRST, user).getDocument().getDocumentId();

        // when
        Throwable refused = catchThrowable(() -> documentService.discard(doctor(), documentId, "잘못 올림"));
        documentService.discard(doctor(), unfinished, "잘못 올림");
        Throwable attaching = catchThrowable(() -> new TransactionTemplate(transactions)
                .executeWithoutResult(status -> documentService.lockVersion(unfinished, 1)));
        documentService.uploadNewVersion(mixed, "application/pdf", SECOND, user);
        Throwable mixedIn = catchThrowable(() -> new TransactionTemplate(transactions)
                .executeWithoutResult(status -> documentService.lockVersion(mixed, 1)));
        Throwable whileAttaching = whileOpen(() -> {
            documentService.lockVersion(confirming, 1);
            consents.attachDocument(consentId, confirming, 1, "0".repeat(64));
        }, () -> documentService.discard(user, confirming, "잘못 올림"));

        // then
        assertThat(refused).isInstanceOf(BusinessException.class);
        assertThat(documentService.read(doctor(), documentId, 1, null).content()).isEqualTo(FIRST);
        assertThat(attaching).isInstanceOf(NotFoundException.class);
        assertThat(mixedIn).isInstanceOf(BusinessException.class).hasMessageContaining("문서가 바뀌었습니다");
        assertThat(whileAttaching).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM medical_documents WHERE document_id = ?", String.class, confirming)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("한 요청 안에서 파일을 만들고 확정하는 사이에 다른 파일이 올라오면 먼저 읽은 값이 아니라 저장된 버전을 보고 멈춘다")
    void versionIsReadAgainWithinOneRequest() throws Exception {
        // given
        Long patientNo = patient();
        Long user = doctor();
        EntityManager opened = factory.createEntityManager();
        TransactionSynchronizationManager.bindResource(factory, new EntityManagerHolder(opened));
        Throwable mixedIn;
        Throwable untouched;
        try {
            Long mixed = documentService.upload(patientNo, null, "CONSENT_FORM", "application/pdf", FIRST, user).getDocument().getDocumentId();
            Long same = documentService.upload(patientNo, null, "CONSENT_FORM", "application/pdf", FIRST, user).getDocument().getDocumentId();
            CompletableFuture.runAsync(() -> {
                TenantContext.setTenantId("T001");
                try {
                    documentService.uploadNewVersion(mixed, "application/pdf", SECOND, user);
                } finally {
                    TenantContext.clear();
                }
            }).get(20, TimeUnit.SECONDS);

            // when
            mixedIn = catchThrowable(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> documentService.lockVersion(mixed, 1)));
            untouched = catchThrowable(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> documentService.lockVersion(same, 1)));
        } finally {
            TransactionSynchronizationManager.unbindResource(factory);
            opened.close();
        }

        // then
        assertThat(mixedIn).isInstanceOf(BusinessException.class).hasMessageContaining("문서가 바뀌었습니다");
        assertThat(untouched).isNull();
    }

    @Test
    @DisplayName("파일을 올린 뒤 업무가 취소되면 문서 기록도 파일도 남지 않는다")
    void fileIsRemovedWhenRolledBack() {
        // given
        Long patientNo = patient();
        String[] key = new String[1];

        // when
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            key[0] = documentService.upload(patientNo, null, "REFERRAL", "application/pdf", FIRST, doctor()).getObjectKey();
            assertThat(storage.exists(key[0])).isTrue();
            status.setRollbackOnly();
        });

        // then
        assertThat(storage.exists(key[0])).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM medical_documents", Integer.class)).isZero();
    }
}
