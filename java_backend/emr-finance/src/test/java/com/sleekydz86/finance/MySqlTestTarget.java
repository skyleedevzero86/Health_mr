package com.sleekydz86.finance;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MySQLContainer;

final class MySqlTestTarget {

    private static MySQLContainer<?> container;

    private MySqlTestTarget() {
    }

    static boolean direct() {
        return "true".equals(System.getenv(DirectMySqlTestSupport.ENABLE_VARIABLE));
    }

    static boolean available() {
        if (direct()) {
            return true;
        }
        if (!"true".equals(System.getenv("HM_TEST_ALLOW_CONTAINER"))) {
            return false;
        }
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable error) {
            return false;
        }
    }

    static synchronized void register(DynamicPropertyRegistry registry) {
        if (direct()) {
            DirectMySqlTestSupport.register(registry);
            return;
        }
        if (container == null) {
            container = new MySQLContainer<>("mysql:8.4")
                    .withDatabaseName("health_mr_test")
                    .withUsername("test")
                    .withPassword("test");
            container.start();
        }
        MySQLContainer<?> started = container;
        registry.add("spring.datasource.mysql.url", started::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", started::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", started::getUsername);
        registry.add("spring.datasource.mysql.password", started::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", started::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }
}
