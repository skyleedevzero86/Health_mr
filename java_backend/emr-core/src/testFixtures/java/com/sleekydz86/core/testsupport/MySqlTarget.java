package com.sleekydz86.core.testsupport;

import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public final class MySqlTarget implements TestTarget {

    static final String DIRECT_VARIABLE = "HM_TEST_MYSQL_DIRECT";
    static final String USER_VARIABLE = "HM_TEST_MYSQL_USER";
    static final String PASSWORD_VARIABLE = "HM_TEST_MYSQL_PASSWORD";
    static final String DIRECT_DATABASE = "health_mr_integration_test";
    private static final String DIRECT_HOST = "localhost";
    private static final int DIRECT_PORT = 3306;
    private static final String ISOLATION_OPTION = "--transaction-isolation=";

    private final String image;
    private String databaseName = "test";
    private String username = "test";
    private String password = "test";
    private String[] command = {};
    private MySQLContainer<?> container;
    private boolean started;

    private MySqlTarget(String image) {
        this.image = image;
    }

    public static MySqlTarget of(String image) {
        return new MySqlTarget(image);
    }

    public static boolean direct() {
        return "true".equals(System.getenv(DIRECT_VARIABLE));
    }

    static boolean containerAllowed() {
        return "true".equals(System.getenv("CI")) || "true".equals(System.getenv("HM_TEST_ALLOW_CONTAINER"));
    }

    static boolean available() {
        return direct() || containerReady();
    }

    static boolean containerReady() {
        if (!containerAllowed()) {
            return false;
        }
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable error) {
            return false;
        }
    }

    public MySqlTarget withDatabaseName(String value) {
        databaseName = value;
        return this;
    }

    public MySqlTarget withUsername(String value) {
        username = value;
        return this;
    }

    public MySqlTarget withPassword(String value) {
        password = value;
        return this;
    }

    public MySqlTarget withCommand(String... value) {
        command = value;
        return this;
    }

    public synchronized boolean isRunning() {
        return started;
    }

    @Override
    public synchronized void start() {
        if (started) {
            return;
        }
        if (direct()) {
            requireCredentials();
            isolation();
            started = true;
            wipe();
            return;
        }
        if (!containerAllowed()) {
            throw new IllegalStateException("임시 컨테이너가 허용되지 않아 시험을 중단한다.");
        }
        container = new MySQLContainer<>(image)
                .withDatabaseName(databaseName)
                .withUsername(username)
                .withPassword(password);
        if (command.length > 0) {
            container.withCommand(command);
        }
        container.start();
        started = true;
    }

    @Override
    public synchronized void stop() {
        if (!started) {
            return;
        }
        if (direct()) {
            wipe();
        } else {
            container.stop();
        }
        started = false;
    }

    public String getJdbcUrl() {
        start();
        return direct() ? directUrl() : container.getJdbcUrl();
    }

    public String getUsername() {
        return direct() ? System.getenv(USER_VARIABLE) : username;
    }

    public String getPassword() {
        return direct() ? System.getenv(PASSWORD_VARIABLE) : password;
    }

    public String getDriverClassName() {
        return "com.mysql.cj.jdbc.Driver";
    }

    public Connection adminConnection() throws SQLException {
        String url = getJdbcUrl();
        if (!direct()) {
            return DriverManager.getConnection(url, "root", password);
        }
        Connection connection = DriverManager.getConnection(url, getUsername(), getPassword());
        try {
            requireAllowed(connection.getCatalog());
        } catch (RuntimeException error) {
            connection.close();
            throw error;
        }
        return connection;
    }

    public void recreateDatabase() throws SQLException {
        start();
        if (direct()) {
            wipe();
            return;
        }
        String server = "jdbc:mysql://" + container.getHost() + ":"
                + container.getMappedPort(MySQLContainer.MYSQL_PORT) + "/";
        try (Connection connection = DriverManager.getConnection(server, "root", password);
             Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + databaseName);
            statement.execute("CREATE DATABASE " + databaseName);
            statement.execute("GRANT ALL PRIVILEGES ON " + databaseName + ".* TO '" + username + "'@'%'");
        }
    }

    static void requireAllowed(String database) {
        if (!DIRECT_DATABASE.equals(database)) {
            throw new IllegalStateException("시험 전용 데이터베이스가 아닌 " + database + " 에 연결됐다. 시험을 중단한다.");
        }
    }

    private static void requireCredentials() {
        String user = System.getenv(USER_VARIABLE);
        if (user == null || user.isBlank() || System.getenv(PASSWORD_VARIABLE) == null) {
            throw new IllegalStateException(USER_VARIABLE + " 와 " + PASSWORD_VARIABLE + " 환경 변수가 필요하다.");
        }
    }

    private String isolation() {
        String found = null;
        for (String option : command) {
            if (!option.startsWith(ISOLATION_OPTION)) {
                throw new IllegalStateException("직접 접속에서는 서버 옵션 " + option + " 을 쓸 수 없다. 시험을 중단한다.");
            }
            found = option.substring(ISOLATION_OPTION.length());
        }
        return found;
    }

    private String directUrl() {
        String url = "jdbc:mysql://" + DIRECT_HOST + ":" + DIRECT_PORT + "/" + DIRECT_DATABASE;
        String isolation = isolation();
        return isolation == null ? url : url + "?sessionVariables=transaction_isolation='" + isolation + "'";
    }

    private void wipe() {
        try (Connection connection = adminConnection(); Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION lock_wait_timeout = 20");
            statement.execute("SET FOREIGN_KEY_CHECKS = 0");
            for (String view : names(statement, "SELECT table_name FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_type = 'VIEW'")) {
                statement.execute("DROP VIEW `" + view + "`");
            }
            for (String table : names(statement, "SELECT table_name FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'")) {
                statement.execute("DROP TABLE `" + table + "`");
            }
            List<String> left = names(statement,
                    "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()");
            if (!left.isEmpty()) {
                throw new IllegalStateException("시험 스키마에 표가 남아 시험을 중단한다. 개수=" + left.size());
            }
        } catch (SQLException error) {
            throw new IllegalStateException("시험 스키마를 비우지 못해 시험을 중단한다.", error);
        }
    }

    private static List<String> names(Statement statement, String sql) throws SQLException {
        List<String> found = new ArrayList<>();
        try (ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                found.add(rows.getString(1));
            }
        }
        return found;
    }
}
