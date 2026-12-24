package com.sleekydz86.finance;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@DisplayName("접수의 예약 번호 V84 V85")
@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
class CheckInReservationMigrationDirectMySqlTest {

    private static final Path MIGRATION = Path.of("..", "db", "mysql", "migration");

    private Connection connection;
    private Statement statement;

    @BeforeEach
    void setUp() throws Exception {
        String url = DirectMySqlTestSupport.jdbcUrl();
        DirectMySqlTestSupport.requireAllowedTarget(url);
        connection = DriverManager.getConnection(url,
                System.getenv(DirectMySqlTestSupport.USER_VARIABLE),
                System.getenv(DirectMySqlTestSupport.PASSWORD_VARIABLE));
        DirectMySqlTestSupport.requireAllowedConnection(connection);
        statement = connection.createStatement();
        dropOwned();
        statement.execute("CREATE TABLE reservation (reservation_id BIGINT PRIMARY KEY, patient_no BIGINT NOT NULL)");
        statement.execute("CREATE TABLE check_in (check_in_id BIGINT PRIMARY KEY, patient_no BIGINT NOT NULL, dup_slot INT NULL)");
        statement.execute("INSERT INTO reservation VALUES (1, 7)");
        statement.execute("INSERT INTO check_in VALUES (10, 7, 1), (11, 7, NULL)");
    }

    @AfterEach
    void tearDown() throws Exception {
        try {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
            dropOwned();
        } finally {
            statement.close();
            connection.close();
        }
    }

    private void dropOwned() throws SQLException {
        statement.execute("SET FOREIGN_KEY_CHECKS = 0");
        try {
            statement.execute("DROP TABLE IF EXISTS check_in");
            statement.execute("DROP TABLE IF EXISTS reservation");
        } finally {
            statement.execute("SET FOREIGN_KEY_CHECKS = 1");
        }
    }

    private void migrate() {
        for (String name : List.of("V84__Add_check_in_reservation_column.sql", "V85__Add_check_in_reservation_foreign_key.sql")) {
            ScriptUtils.executeSqlScript(connection, new FileSystemResource(MIGRATION.resolve(name)));
        }
    }

    private long scalar(String sql) throws SQLException {
        try (ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    @Test
    @DisplayName("두 번 실행해도 오류가 없고 이미 있는 접수의 예약 번호를 짐작해 채우지 않는다")
    void isRepeatableAndKeepsExistingRows() throws Exception {
        // given
        migrate();

        // when
        migrate();

        // then
        assertThat(scalar("SELECT COUNT(*) FROM check_in")).isEqualTo(2);
        assertThat(scalar("SELECT COUNT(*) FROM check_in WHERE reservation_id IS NOT NULL")).isZero();
    }

    @Test
    @DisplayName("없는 예약 번호와 같은 예약의 두 번째 접수를 막고 취소한 접수는 막지 않는다")
    void rejectsUnknownAndDuplicateReservation() throws Exception {
        // given
        migrate();
        statement.execute("UPDATE check_in SET reservation_id = 1 WHERE check_in_id = 11");
        statement.execute("UPDATE check_in SET reservation_id = 1 WHERE check_in_id = 10");

        // when
        Throwable unknown = catchThrowable(() -> statement.execute("INSERT INTO check_in VALUES (12, 7, NULL, 99)"));
        Throwable duplicate = catchThrowable(() -> statement.execute("INSERT INTO check_in VALUES (13, 7, 1, 1)"));

        // then
        assertThat(unknown).isInstanceOf(SQLIntegrityConstraintViolationException.class);
        assertThat(duplicate).isInstanceOf(SQLIntegrityConstraintViolationException.class);
        assertThat(scalar("SELECT COUNT(*) FROM check_in WHERE reservation_id = 1")).isEqualTo(2);
    }
}
