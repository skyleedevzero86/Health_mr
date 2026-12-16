package com.sleekydz86.fhir.hl7v2;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = Hl7v2InboundMigrationMySqlTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class Hl7v2InboundMigrationMySqlTest {

    private static final Path MIGRATION = Path.of("..", "db", "mysql", "migration",
            "V20__Create_hl7_inbound_message_table.sql");

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("hl7_migration")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        if (!MYSQL.isRunning()) {
            MYSQL.start();
        }
        try (java.sql.Connection connection = java.sql.DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             java.sql.Statement statement = connection.createStatement()) {
            StringBuilder body = new StringBuilder();
            for (String line : Files.readAllLines(MIGRATION.toAbsolutePath().normalize())) {
                if (!line.stripLeading().startsWith("--")) {
                    body.append(line).append('\n');
                }
            }
            for (int run = 0; run < 2; run++) {
                for (String sql : body.toString().split(";")) {
                    if (!sql.isBlank()) {
                        statement.execute(sql);
                    }
                }
            }
        } catch (java.io.IOException | java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
    }

    @Configuration
    @EnableAutoConfiguration
    @EntityScan("com.sleekydz86.fhir.hl7v2")
    @EnableJpaRepositories("com.sleekydz86.fhir.hl7v2")
    static class Config {
    }

    @Autowired
    private Hl7InboundMessageRepository repository;

    @org.junit.jupiter.api.BeforeEach
    void clean() {
        repository.deleteAll();
    }

    @Test
    @DisplayName("V20 마이그레이션을 두 번 실행해도 안전하고 만든 표가 엔티티 매핑 검증을 통과한다")
    void migrationMatchesEntityAndIsIdempotent() {
        // given when then
        assertThat(repository.count()).isZero();
    }

    @Test
    @DisplayName("마이그레이션이 만든 표에서도 제어 번호는 대소문자를 구분하고 보낸 쪽이 같으면 중복이 막힌다")
    void migratedTableIsCaseSensitiveAndUniquePerSender() {
        // given
        repository.saveAndFlush(Hl7InboundMessageEntity.of("ctrl-1", "a".repeat(64), "ADT^A04", "APP", "FAC", "AA", "ack", 1L));

        // when
        repository.saveAndFlush(Hl7InboundMessageEntity.of("CTRL-1", "b".repeat(64), "ADT^A04", "APP", "FAC", "AA", "ack", 1L));
        repository.saveAndFlush(Hl7InboundMessageEntity.of("ctrl-1", "c".repeat(64), "ADT^A04", "APP", "OTHER", "AA", "ack", 1L));

        // then
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> repository.saveAndFlush(
                Hl7InboundMessageEntity.of("ctrl-1", "d".repeat(64), "ADT^A04", "APP", "FAC", "AA", "ack", 1L)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(repository.count()).isEqualTo(3);
    }
}
