package com.sleekydz86.care.consent;

import com.sleekydz86.care.consent.repository.ConsentInstanceRepository;
import com.sleekydz86.care.consent.repository.ConsentSignatureRepository;
import com.sleekydz86.care.consent.repository.ConsentTemplateRepository;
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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = ConsentMigrationMySqlTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class ConsentMigrationMySqlTest {

    private static final Path MIGRATIONS = Path.of("..", "db", "mysql", "migration");

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("consent_migration")
            .withUsername("test")
            .withPassword("test");

    private static final String STATUS_COLUMN_QUERY = "SELECT column_type, is_nullable, column_default, "
            + "character_set_name, collation_name, extra, column_comment FROM information_schema.columns "
            + "WHERE table_schema = DATABASE() AND table_name = 'consent_instances' AND column_name = 'status'";
    private static Map<String, String> statusColumnBeforeV21;

    private static Map<String, String> readStatusColumn(java.sql.Statement statement) throws java.sql.SQLException {
        try (java.sql.ResultSet rows = statement.executeQuery(STATUS_COLUMN_QUERY)) {
            rows.next();
            Map<String, String> column = new java.util.LinkedHashMap<>();
            for (String name : new String[]{"column_type", "is_nullable", "column_default", "character_set_name",
                    "collation_name", "extra", "column_comment"}) {
                column.put(name, rows.getString(name));
            }
            return column;
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        if (!MYSQL.isRunning()) {
            MYSQL.start();
        }
        try (java.sql.Connection connection = java.sql.DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             java.sql.Statement statement = connection.createStatement()) {
            for (String file : new String[]{"V16__Create_consent_template_table.sql",
                    "V17__Create_consent_instance_table.sql", "V18__Create_consent_signature_table.sql",
                    "V19__Add_consent_document_version_column.sql",
                    "SNAPSHOT",
                    "V21__Update_consent_status_column_comment.sql", "V21__Update_consent_status_column_comment.sql"}) {
                if (file.equals("SNAPSHOT")) {
                    statusColumnBeforeV21 = readStatusColumn(statement);
                    continue;
                }
                Path path = MIGRATIONS.resolve(file).toAbsolutePath().normalize();
                assertThat(Files.exists(path)).as(path.toString()).isTrue();
                StringBuilder body = new StringBuilder();
                for (String line : Files.readAllLines(path)) {
                    if (!line.stripLeading().startsWith("--")) {
                        body.append(line).append('\n');
                    }
                }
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
    @EntityScan("com.sleekydz86.care.consent.entity")
    @EnableJpaRepositories("com.sleekydz86.care.consent.repository")
    static class Config {
    }

    @Autowired
    private ConsentTemplateRepository templateRepository;

    @Autowired
    private ConsentInstanceRepository instanceRepository;

    @Autowired
    private ConsentSignatureRepository signatureRepository;

    @Autowired
    private javax.sql.DataSource dataSource;

    @Test
    @DisplayName("V21을 두 번 실행한 뒤에도 상태 열은 설명만 바뀌고 종류 기본값 문자셋 정렬은 실행 전과 같다")
    void statusColumnOnlyCommentChanged() throws Exception {
        // given
        Map<String, String> after;
        try (java.sql.Connection connection = dataSource.getConnection();
             java.sql.Statement statement = connection.createStatement()) {

            // when
            after = readStatusColumn(statement);
        }

        // then
        Map<String, String> beforeWithoutComment = new java.util.LinkedHashMap<>(statusColumnBeforeV21);
        Map<String, String> afterWithoutComment = new java.util.LinkedHashMap<>(after);
        beforeWithoutComment.remove("column_comment");
        afterWithoutComment.remove("column_comment");
        assertThat(afterWithoutComment).isEqualTo(beforeWithoutComment);
        assertThat(statusColumnBeforeV21.get("column_comment")).doesNotContain("취소");
        assertThat(after.get("column_comment")).isEqualTo("발행 서명 확정 대체 취소");
        assertThat(after.get("column_type")).isEqualTo("varchar(20)");
        assertThat(after.get("is_nullable")).isEqualTo("NO");
    }

    @Test
    @DisplayName("V16부터 V19와 V21까지 적용한 표가 엔티티 매핑 검증을 통과한다")
    void migrationsMatchEntityMapping() {
        // given when then
        assertThat(templateRepository.count()).isZero();
        assertThat(instanceRepository.count()).isZero();
        assertThat(signatureRepository.count()).isZero();
    }
}
