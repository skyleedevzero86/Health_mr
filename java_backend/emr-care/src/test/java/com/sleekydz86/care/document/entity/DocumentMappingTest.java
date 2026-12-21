package com.sleekydz86.care.document.entity;

import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentMappingTest {

    private SessionFactory sessionFactory;

    @BeforeEach
    void setUp() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", "jdbc:h2:mem:care-" + UUID.randomUUID())
                .applySetting("hibernate.connection.driver_class", "org.h2.Driver")
                .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                .build();
        sessionFactory = new MetadataSources(registry)
                .addAnnotatedClass(MedicalDocumentEntity.class)
                .addAnnotatedClass(DocumentVersionEntity.class)
                .buildMetadata()
                .buildSessionFactory();
    }

    @AfterEach
    void tearDown() {
        sessionFactory.close();
    }

    @Test
    @DisplayName("문서와 버전이 저장되고 다시 읽힌다")
    void documentAndVersionsArePersisted() {
        // given
        Long documentId = sessionFactory.fromTransaction(session -> {
            MedicalDocumentEntity document = MedicalDocumentEntity.create("T001", 100L, 7L, "SCAN", 5L);
            session.persist(document);
            session.persist(DocumentVersionEntity.of(document, 1, "a".repeat(64), "key-1", "application/pdf", 10L, 5L));
            document.moveToVersion(1);
            return document.getDocumentId();
        });

        // when
        MedicalDocumentEntity loaded = sessionFactory.fromSession(session -> session.find(MedicalDocumentEntity.class, documentId));

        // then
        assertThat(loaded.getPatientNo()).isEqualTo(100L);
        assertThat(loaded.getCurrentVersion()).isEqualTo(1);
        assertThat(loaded.getStatus()).isEqualTo(DocumentStatus.ACTIVE);
    }

    @Test
    @DisplayName("같은 문서에 같은 버전 번호를 두 번 저장할 수 없다")
    void duplicateVersionNumberIsRejected() {
        // given
        MedicalDocumentEntity document = MedicalDocumentEntity.create("T001", 100L, null, "SCAN", 5L);
        sessionFactory.inTransaction(session -> {
            session.persist(document);
            session.persist(DocumentVersionEntity.of(document, 1, "a".repeat(64), "key-1", "application/pdf", 10L, 5L));
        });

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> sessionFactory.inTransaction(session ->
                session.persist(DocumentVersionEntity.of(document, 1, "b".repeat(64), "key-2", "application/pdf", 10L, 5L))));

        // then
        assertThat(thrown).isNotNull();
    }
}
