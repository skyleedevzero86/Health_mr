package com.sleekydz86.emrclinical;

import com.sleekydz86.emrclinical.prescription.dur.service.DurImportResult;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class DurImportMySqlIntegrationTest {

    private static final Path MIGRATION_DIR = Path.of("..", "db", "mysql", "migration");

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("health_mr_dur_test")
            .withUsername("test")
            .withPassword("test");

    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbcTemplate;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void createTables() throws Exception {
        dataSource = new DriverManagerDataSource(
                MYSQL.getJdbcUrl() + "?rewriteBatchedStatements=true&characterEncoding=UTF-8",
                MYSQL.getUsername(), MYSQL.getPassword());
        jdbcTemplate = new JdbcTemplate(dataSource);
        try (Connection connection = dataSource.getConnection()) {
            runMigration(connection, "V4__Create_dur_contraindication_table.sql");
            runMigration(connection, "V5__Create_drug_code_mapping_table.sql");
        }
    }

    private static void runMigration(Connection connection, String fileName) {
        ScriptUtils.executeSqlScript(connection,
                new EncodedResource(new FileSystemResource(MIGRATION_DIR.resolve(fileName)), StandardCharsets.UTF_8));
    }

    private DurImportService service() {
        DurImportService service = new DurImportService(dataSource);
        ReflectionTestUtils.setField(service, "directoryPath", tempDir.toString());
        return service;
    }

    private void write(String fileName, String content) throws IOException {
        Files.write(tempDir.resolve(fileName), content.getBytes(Charset.forName("MS949")));
    }

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.update("DELETE FROM dur_contraindication");
        jdbcTemplate.update("DELETE FROM drug_code_mapping");
    }

    @Test
    @DisplayName("마이그레이션 두 파일이 MySQL에서 실행되고 다시 실행해도 오류가 없다")
    void migrationsRunAndRepeat() throws Exception {
        // given
        List<String> expectedTables = List.of("dur_contraindication", "drug_code_mapping");

        // when
        try (Connection connection = dataSource.getConnection()) {
            runMigration(connection, "V4__Create_dur_contraindication_table.sql");
            runMigration(connection, "V5__Create_drug_code_mapping_table.sql");
        }
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()", String.class);

        // then
        assertThat(tables).containsAll(expectedTables);
    }

    @Test
    @DisplayName("한글 사유와 8자리 코드와 날짜가 MySQL에 그대로 저장된다")
    void importStoresValuesOnMySql() throws IOException {
        // given
        write("건강보험심사평가원_약가마스터_의약품표준코드_20261130.csv",
                "한글상품명,품목기준코드,제품코드(개정후),취소일자\n가약,200000001,644000001,\n나약,200000002,55000002,2026-02-02\n");
        write("한국의약품안전관리원_병용금기약물_20260731.csv",
                "제품코드A,제품코드B,제품명A,제품명B,고시번호,고시적용일,금기사유\n"
                        + "644000001,55000002,가약,나약,2026001,2026-07-01,함께 쓰면 안 됩니다\n");

        // when
        DurImportResult result = service().importAll();
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT product_code_b, product_code_b_raw, reason, applied_date FROM dur_contraindication");
        Integer cancelledCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM drug_code_mapping WHERE cancelled = 1", Integer.class);

        // then
        assertThat(result.getMappingPairs()).isEqualTo(2);
        assertThat(result.getContraindicationInserted()).isEqualTo(1);
        assertThat(row.get("product_code_b")).isEqualTo("055000002");
        assertThat(row.get("product_code_b_raw")).isEqualTo("55000002");
        assertThat(row.get("reason")).isEqualTo("함께 쓰면 안 됩니다");
        assertThat(row.get("applied_date").toString()).isEqualTo("2026-07-01");
        assertThat(cancelledCount).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 품목기준코드와 제품코드 쌍은 유일 조건으로 한 번만 저장된다")
    void uniquePairConstraintHolds() {
        // given
        jdbcTemplate.update("INSERT INTO drug_code_mapping (item_seq, product_code, cancelled) VALUES ('200000001', '644000001', 0)");

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> jdbcTemplate.update(
                "INSERT INTO drug_code_mapping (item_seq, product_code, cancelled) VALUES ('200000001', '644000001', 0)"));

        // then
        assertThat(thrown).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DUR_REAL_DIR", matches = ".+")
    @DisplayName("실제 파일 전체를 가져와도 건수가 맞다 환경변수가 있을 때만 실행")
    void importsRealFiles() {
        // given
        DurImportService service = new DurImportService(dataSource);
        ReflectionTestUtils.setField(service, "directoryPath", System.getenv("DUR_REAL_DIR"));

        // when
        long started = System.currentTimeMillis();
        DurImportResult result = service.importAll();
        long seconds = (System.currentTimeMillis() - started) / 1000;
        Integer contraindicationRows = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dur_contraindication", Integer.class);
        Integer mappingRows = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM drug_code_mapping", Integer.class);
        System.out.println("DUR 실제 파일 가져오기 결과 mappingFile=" + result.getMappingFile()
                + " mappingRowsRead=" + result.getMappingRowsRead()
                + " mappingPairs=" + result.getMappingPairs()
                + " skippedNoProduct=" + result.getMappingSkippedNoProductCode()
                + " skippedInvalid=" + result.getMappingSkippedInvalid()
                + " contraFile=" + result.getContraindicationFile()
                + " contraRead=" + result.getContraindicationRowsRead()
                + " contraInserted=" + result.getContraindicationInserted()
                + " contraSkipped=" + result.getContraindicationSkippedInvalid()
                + " padded=" + result.getPaddedCodes()
                + " seconds=" + seconds);

        // then
        assertThat(contraindicationRows).isEqualTo(result.getContraindicationInserted());
        assertThat(mappingRows).isEqualTo(result.getMappingPairs());
        assertThat(result.getContraindicationInserted() + result.getContraindicationSkippedInvalid())
                .isEqualTo(result.getContraindicationRowsRead());
    }
}
