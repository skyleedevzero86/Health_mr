package com.sleekydz86.emrclinical.config;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TreatmentClickHouseStatisticsProperties.class)
public class StatisticsDatabaseConfig {

    private static final String DEFAULT_URL = "jdbc:clickhouse://localhost:8123/emr_analytics";
    private static final int CONNECTION_TIMEOUT_MILLIS = 3000;
    private static final int READ_TIMEOUT_SECONDS = 10;

    @Bean
    public StatisticsDatabase statisticsDatabase(
            @Value("${CLICKHOUSE_URL:}") String url,
            @Value("${CLICKHOUSE_USER:}") String username,
            @Value("${CLICKHOUSE_PASSWORD:}") String password) {
        HikariDataSource pool = new HikariDataSource();
        pool.setPoolName("statistics");
        pool.setDriverClassName("com.clickhouse.jdbc.ClickHouseDriver");
        pool.setJdbcUrl(url.isBlank() ? DEFAULT_URL : url);
        pool.setUsername(username);
        pool.setPassword(password);
        pool.setMaximumPoolSize(5);
        pool.setMinimumIdle(0);
        pool.setInitializationFailTimeout(-1);
        pool.setConnectionTimeout(CONNECTION_TIMEOUT_MILLIS);
        pool.addDataSourceProperty("socket_timeout", String.valueOf(READ_TIMEOUT_SECONDS * 1000));
        JdbcTemplate jdbc = new JdbcTemplate(pool);
        jdbc.setQueryTimeout(READ_TIMEOUT_SECONDS);
        return new StatisticsDatabase(new NamedParameterJdbcTemplate(jdbc));
    }
}
