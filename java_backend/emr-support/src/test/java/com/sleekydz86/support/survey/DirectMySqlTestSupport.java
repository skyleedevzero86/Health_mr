package com.sleekydz86.support.survey;

import org.springframework.test.context.DynamicPropertyRegistry;

import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;

final class DirectMySqlTestSupport {

    static final String ENABLE_VARIABLE = "HM_TEST_MYSQL_DIRECT";
    static final String USER_VARIABLE = "HM_TEST_MYSQL_USER";
    static final String PASSWORD_VARIABLE = "HM_TEST_MYSQL_PASSWORD";
    static final String ALLOWED_DATABASE = "health_mr_integration_test";
    static final java.util.Set<String> PROTECTED_DATABASES = java.util.Set.of("health_mr", "health_mr_test");
    static final String ALLOWED_HOST = "localhost";
    static final int ALLOWED_PORT = 3306;

    private DirectMySqlTestSupport() {
    }

    static String jdbcUrl() {
        return "jdbc:mysql://" + ALLOWED_HOST + ":" + ALLOWED_PORT + "/" + ALLOWED_DATABASE
                + "?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8&serverTimezone=Asia/Seoul";
    }

    static void requireAllowedTarget(String jdbcUrl) {
        URI uri = URI.create(jdbcUrl.substring("jdbc:".length()));
        String database = uri.getPath() == null ? "" : uri.getPath().replaceFirst("^/", "");
        if (PROTECTED_DATABASES.contains(database)) {
            throw new IllegalStateException("보호 대상 데이터베이스 " + database + " 는 시험 대상이 될 수 없다. 시험을 중단한다.");
        }
        if (!ALLOWED_DATABASE.equals(database) || !ALLOWED_HOST.equals(uri.getHost()) || uri.getPort() != ALLOWED_PORT) {
            throw new IllegalStateException("시험 대상은 " + ALLOWED_HOST + ":" + ALLOWED_PORT + "/" + ALLOWED_DATABASE
                    + " 만 허용된다. 시험을 중단한다.");
        }
    }

    static void requireAllowedConnection(Connection connection) throws SQLException {
        String catalog = connection.getCatalog();
        if (PROTECTED_DATABASES.contains(catalog)) {
            throw new IllegalStateException("보호 대상 데이터베이스 " + catalog + " 에 연결됐다. 시험을 중단한다.");
        }
        if (!ALLOWED_DATABASE.equals(catalog)) {
            throw new IllegalStateException("연결된 데이터베이스가 " + ALLOWED_DATABASE + " 가 아니다. 시험을 중단한다.");
        }
    }

    static void register(DynamicPropertyRegistry registry) {
        String url = jdbcUrl();
        requireAllowedTarget(url);
        String user = System.getenv(USER_VARIABLE);
        String password = System.getenv(PASSWORD_VARIABLE);
        if (user == null || user.isBlank() || password == null) {
            throw new IllegalStateException(USER_VARIABLE + " 와 " + PASSWORD_VARIABLE + " 환경 변수가 필요하다.");
        }
        try (Connection probe = java.sql.DriverManager.getConnection(url, user, password)) {
            requireAllowedConnection(probe);
        } catch (SQLException error) {
            throw new IllegalStateException("시험 전용 데이터베이스에 접속하지 못했다. 시험을 중단한다.");
        }
        registry.add("spring.datasource.mysql.url", () -> url);
        registry.add("spring.datasource.mysql.jdbc-url", () -> url);
        registry.add("spring.datasource.mysql.username", () -> user);
        registry.add("spring.datasource.mysql.password", () -> password);
        registry.add("spring.datasource.mysql.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }
}
