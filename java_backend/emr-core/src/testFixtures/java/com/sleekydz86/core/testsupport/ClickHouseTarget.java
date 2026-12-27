package com.sleekydz86.core.testsupport;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.clickhouse.ClickHouseContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

public final class ClickHouseTarget implements TestTarget {

    static final String DIRECT_VARIABLE = "HM_TEST_CLICKHOUSE_DIRECT";
    static final String USER_VARIABLE = "HM_TEST_CLICKHOUSE_USER";
    static final String PASSWORD_VARIABLE = "HM_TEST_CLICKHOUSE_PASSWORD";
    static final String DIRECT_DATABASE = "health_mr_stats_test";
    private static final String DIRECT_URL = "jdbc:clickhouse://localhost:8123/" + DIRECT_DATABASE;
    private static final String CLOSED_URL = "jdbc:clickhouse://127.0.0.1:1/none";
    private static final Path TABLES = Path.of("..", "pipeline-python", "sql", "clickhouse");

    private final String image;
    private ClickHouseContainer container;
    private boolean started;

    private ClickHouseTarget(String image) {
        this.image = image;
    }

    public static ClickHouseTarget of(String image) {
        return new ClickHouseTarget(image);
    }

    static boolean available() {
        return direct() || MySqlTarget.containerReady();
    }

    private static boolean direct() {
        return "true".equals(System.getenv(DIRECT_VARIABLE));
    }

    @Override
    public synchronized void start() {
        if (started || !available()) {
            return;
        }
        if (!direct()) {
            container = new ClickHouseContainer(image);
            container.start();
        }
        started = true;
        wipe();
        createTables();
    }

    @Override
    public synchronized void stop() {
        if (!started) {
            return;
        }
        if (container == null) {
            wipe();
        } else {
            container.stop();
        }
        started = false;
    }

    public String getJdbcUrl() {
        start();
        return !started ? CLOSED_URL : container == null ? DIRECT_URL : container.getJdbcUrl();
    }

    public String getUsername() {
        return container == null ? String.valueOf(System.getenv(USER_VARIABLE)) : container.getUsername();
    }

    public String getPassword() {
        return container == null ? String.valueOf(System.getenv(PASSWORD_VARIABLE)) : container.getPassword();
    }

    public JdbcTemplate jdbc() {
        return new JdbcTemplate(new DriverManagerDataSource(getJdbcUrl(), getUsername(), getPassword()));
    }

    public void clear() {
        JdbcTemplate jdbc = jdbc();
        tables(jdbc).forEach(table -> jdbc.execute("TRUNCATE TABLE " + table));
    }

    static void requireAllowed(String database) {
        if (!DIRECT_DATABASE.equals(database)) {
            throw new IllegalStateException("시험 전용 데이터베이스가 아닌 " + database + " 에 연결됐다. 시험을 중단한다.");
        }
    }

    private void wipe() {
        JdbcTemplate jdbc = jdbc();
        if (container == null) {
            requireAllowed(jdbc.queryForObject("SELECT currentDatabase()", String.class));
        }
        tables(jdbc).forEach(table -> jdbc.execute("DROP TABLE " + table));
    }

    private void createTables() {
        JdbcTemplate jdbc = jdbc();
        try (Stream<Path> files = Files.list(TABLES)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".sql")).sorted().toList()) {
                for (String statement : Files.readString(file).replaceAll("(?m)^\\s*--.*$", "").split(";")) {
                    if (!statement.isBlank()) {
                        jdbc.execute(statement);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> tables(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT name FROM system.tables WHERE database = currentDatabase()", String.class);
    }
}
