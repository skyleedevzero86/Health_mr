package com.sleekydz86.app;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import com.sleekydz86.core.security.encryption.PassportEncryptedConverter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Testcontainers(disabledWithoutDocker = true)
class SchemaValidateStartupMySqlTest {

    private static final String DATABASE = "schema_validate";
    private static final Path MIGRATIONS = Path.of("..", "db", "mysql", "migration");
    private static final String V25 = "V25__Modify_patient_passport_column_length.sql";
    private static final String V26 = "V26__Add_patient_passport_enc_version_column.sql";
    private static final String V27 = "V27__Create_encryption_key_check_table.sql";

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName(DATABASE)
            .withUsername("test")
            .withPassword("test");

    private BlindIndexService savedBlindIndex;
    private ApplicationContext savedEncryptedConverterContext;
    private ApplicationContext savedPassportConverterContext;

    @BeforeAll
    static void createBaselineFromEntities() throws Exception {
        rootExecute("DROP DATABASE IF EXISTS " + DATABASE);
        rootExecute("CREATE DATABASE " + DATABASE);
        rootExecute("GRANT ALL PRIVILEGES ON " + DATABASE + ".* TO 'test'@'%'");
        BlindIndexService blindIndex = (BlindIndexService) ReflectionTestUtils.getField(BlindIndexService.class, "instance");
        ApplicationContext encrypted = (ApplicationContext) ReflectionTestUtils.getField(
                EncryptedStringConverter.class, "applicationContext");
        ApplicationContext passport = (ApplicationContext) ReflectionTestUtils.getField(
                PassportEncryptedConverter.class, "applicationContext");
        try (ConfigurableApplicationContext ignored = start("create")) {
            assertThat(ignored.isActive()).isTrue();
            createReservedWordLeaveTable();
        } finally {
            ReflectionTestUtils.setField(BlindIndexService.class, "instance", blindIndex);
            ReflectionTestUtils.setField(EncryptedStringConverter.class, "applicationContext", encrypted);
            ReflectionTestUtils.setField(PassportEncryptedConverter.class, "applicationContext", passport);
        }
    }

    @BeforeEach
    void saveStaticsAndRestoreOldSchema() throws Exception {
        savedBlindIndex = (BlindIndexService) ReflectionTestUtils.getField(BlindIndexService.class, "instance");
        savedEncryptedConverterContext = (ApplicationContext) ReflectionTestUtils.getField(
                EncryptedStringConverter.class, "applicationContext");
        savedPassportConverterContext = (ApplicationContext) ReflectionTestUtils.getField(
                PassportEncryptedConverter.class, "applicationContext");
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS encryption_key_check");
            if (columnExists(statement, "patient", "passport_enc_version")) {
                statement.execute("ALTER TABLE patient DROP COLUMN passport_enc_version");
            }
            statement.execute("ALTER TABLE patient MODIFY COLUMN patient_passport VARCHAR(50) NULL");
        }
    }

    @AfterEach
    void restoreStatics() {
        ReflectionTestUtils.setField(BlindIndexService.class, "instance", savedBlindIndex);
        ReflectionTestUtils.setField(EncryptedStringConverter.class, "applicationContext", savedEncryptedConverterContext);
        ReflectionTestUtils.setField(PassportEncryptedConverter.class, "applicationContext", savedPassportConverterContext);
    }

    @Test
    @DisplayName("V25 V26 V27을 실제 SQL로 적용한 스키마에서 validate 설정으로 전체 앱이 기동하고 스키마를 바꾸지 않는다")
    void appStartsWithValidateAfterRealMigrations() throws Exception {
        // given
        applyMigrations(V25, V26, V27);
        List<String> before = schemaSnapshot();

        // when
        Throwable thrown = catchThrowable(() -> {
            try (ConfigurableApplicationContext context = start("validate")) {
                assertThat(context.isActive()).isTrue();
            }
        });

        // then
        assertThat(thrown).isNull();
        assertThat(schemaSnapshot()).isEqualTo(before);
        assertThat(passportColumnLength()).isEqualTo(500L);
        assertThat(columnExists("patient", "passport_enc_version")).isTrue();
        assertThat(tableExists("encryption_key_check")).isTrue();
    }

    @Test
    @DisplayName("V26을 빼면 validate 기동이 버전 열이 없다는 이유로 실패하고 스키마를 고치지 않는다")
    void missingV26FailsValidateStartup() throws Exception {
        // given
        applyMigrations(V25, V27);
        List<String> before = schemaSnapshot();

        // when
        Throwable thrown = catchThrowable(() -> start("validate").close());

        // then
        assertThat(thrown).isNotNull();
        assertThat(messageChain(thrown)).contains("passport_enc_version");
        assertThat(schemaSnapshot()).isEqualTo(before);
        assertThat(columnExists("patient", "passport_enc_version")).isFalse();
    }

    @Test
    @DisplayName("V27을 빼면 validate 기동이 키 확인 표가 없다는 이유로 실패하고 표를 만들지 않는다")
    void missingV27FailsValidateStartup() throws Exception {
        // given
        applyMigrations(V25, V26);
        List<String> before = schemaSnapshot();

        // when
        Throwable thrown = catchThrowable(() -> start("validate").close());

        // then
        assertThat(thrown).isNotNull();
        assertThat(messageChain(thrown)).contains("encryption_key_check");
        assertThat(schemaSnapshot()).isEqualTo(before);
        assertThat(tableExists("encryption_key_check")).isFalse();
    }

    @Test
    @DisplayName("V25를 빼도 validate는 열 길이를 보지 않아 통과하므로 열 길이는 따로 확인해야 한다")
    void validateDoesNotCatchMissingV25ColumnLength() throws Exception {
        // given
        applyMigrations(V26, V27);

        // when
        Throwable thrown = catchThrowable(() -> {
            try (ConfigurableApplicationContext context = start("validate")) {
                assertThat(context.isActive()).isTrue();
            }
        });

        // then
        assertThat(thrown).isNull();
        assertThat(passportColumnLength()).isEqualTo(50L);
    }

    private static ConfigurableApplicationContext start(String ddlAuto) {
        List<String> args = new ArrayList<>(List.of(
                "--spring.profiles.active=test",
                "--spring.datasource.mysql.url=" + MYSQL.getJdbcUrl(),
                "--spring.datasource.mysql.jdbc-url=" + MYSQL.getJdbcUrl(),
                "--spring.datasource.mysql.username=" + MYSQL.getUsername(),
                "--spring.datasource.mysql.password=" + MYSQL.getPassword(),
                "--spring.datasource.mysql.driver-class-name=" + MYSQL.getDriverClassName(),
                "--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.MySQLDialect",
                "--spring.jpa.hibernate.ddl-auto=" + ddlAuto,
                "--spring.main.allow-bean-definition-overriding=true",
                "--app.scheduling.enabled=false",
                "--server.port=0",
                "--management.server.port=0"));
        return new SpringApplicationBuilder(EmrApplication.class)
                .initializers(context -> {
                    GenericApplicationContext generic = (GenericApplicationContext) context;
                    generic.registerBean("redisConnectionFactory", RedisConnectionFactory.class,
                            () -> Mockito.mock(RedisConnectionFactory.class));
                    generic.registerBean("stringRedisTemplate", StringRedisTemplate.class,
                            () -> Mockito.mock(StringRedisTemplate.class));
                })
                .run(args.toArray(String[]::new));
    }

    private static void createReservedWordLeaveTable() throws SQLException {
        try (Connection connection = DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS `leave` ("
                    + "end_date date NOT NULL, start_date date NOT NULL, created_date datetime(6), "
                    + "last_modified_date datetime(6), leave_id bigint NOT NULL AUTO_INCREMENT, "
                    + "user_id bigint NOT NULL, intt_cd varchar(10), status varchar(20) NOT NULL, "
                    + "reason varchar(500), leave_type enum ('ANNUAL','ETC','SICK') NOT NULL, "
                    + "PRIMARY KEY (leave_id)) ENGINE=InnoDB");
        }
    }

    private static String serverUrl() {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MySQLContainer.MYSQL_PORT) + "/";
    }

    private static void rootExecute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(serverUrl(), "root", MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
    }

    private void applyMigrations(String... files) throws Exception {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            for (String file : files) {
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
        }
    }

    private List<String> schemaSnapshot() throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            try (ResultSet result = statement.executeQuery(
                    "SELECT CONCAT_WS('|', table_name, column_name, column_type, is_nullable, "
                            + "IFNULL(column_default, '<null>'), IFNULL(character_maximum_length, -1)) "
                            + "FROM information_schema.columns WHERE table_schema = DATABASE() ORDER BY table_name, column_name")) {
                while (result.next()) {
                    rows.add("C|" + result.getString(1));
                }
            }
            try (ResultSet result = statement.executeQuery(
                    "SELECT CONCAT_WS('|', table_name, index_name, non_unique, seq_in_index, column_name) "
                            + "FROM information_schema.statistics WHERE table_schema = DATABASE() "
                            + "ORDER BY table_name, index_name, seq_in_index")) {
                while (result.next()) {
                    rows.add("I|" + result.getString(1));
                }
            }
        }
        return rows;
    }

    private long passportColumnLength() throws SQLException {
        try (Connection connection = connect(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT character_maximum_length FROM information_schema.columns "
                     + "WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'patient_passport'")) {
            result.next();
            return result.getLong(1);
        }
    }

    private boolean columnExists(String table, String column) throws SQLException {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            return columnExists(statement, table, column);
        }
    }

    private static boolean columnExists(Statement statement, String table, String column) throws SQLException {
        try (ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = '" + table + "' AND column_name = '" + column + "'")) {
            result.next();
            return result.getLong(1) > 0;
        }
    }

    private boolean tableExists(String table) throws SQLException {
        try (Connection connection = connect(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM information_schema.tables "
                     + "WHERE table_schema = DATABASE() AND table_name = '" + table + "'")) {
            result.next();
            return result.getLong(1) > 0;
        }
    }

    private String messageChain(Throwable thrown) {
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            messages.append(cause.getMessage()).append('\n');
        }
        return messages.toString();
    }
}
