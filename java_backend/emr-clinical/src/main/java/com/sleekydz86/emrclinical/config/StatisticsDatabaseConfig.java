package com.sleekydz86.emrclinical.config;

import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.SingleSendDataSource;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsLoadMetrics;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsResultUses;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TreatmentClickHouseStatisticsProperties.class)
public class StatisticsDatabaseConfig {

    private static final String DRIVER = "com.clickhouse.jdbc.ClickHouseDriver";
    private static final String DEFAULT_URL = "jdbc:clickhouse://localhost:8123/emr_analytics";
    private static final int CONNECTION_TIMEOUT_MILLIS = 3000;
    private static final int USE_TIMEOUT_SECONDS = 5;

    @Bean(defaultCandidate = false)
    @ConditionalOnProperty("statistics.use-pool-size")
    public HikariDataSource statisticsUseDataSource(
            @Value("${statistics.use-pool-size}") int size,
            @Qualifier("mysqlDataSource") DataSource mysql) throws SQLException {
        HikariDataSource shared = mysql.unwrap(HikariDataSource.class);
        HikariDataSource pool = pool("statistics-use");
        pool.setMaximumPoolSize(size);
        pool.setDriverClassName(shared.getDriverClassName());
        pool.setJdbcUrl(shared.getJdbcUrl());
        pool.setUsername(shared.getUsername());
        pool.setPassword(shared.getPassword());
        pool.setDataSourceProperties(shared.getDataSourceProperties());
        return pool;
    }

    @Bean
    public StatisticsDatabase statisticsDatabase(
            @Value("${CLICKHOUSE_URL:}") String url,
            @Value("${CLICKHOUSE_USER:}") String username,
            @Value("${CLICKHOUSE_PASSWORD:}") String password,
            @Qualifier("mysqlDataSource") DataSource shared,
            @Qualifier("statisticsUseDataSource") ObjectProvider<DataSource> separate) {
        DataSource mysql = separate.getIfAvailable(() -> shared);
        String address = url.isBlank() ? DEFAULT_URL : url;
        HikariDataSource pool = pool("statistics");
        pool.setDriverClassName(DRIVER);
        pool.setJdbcUrl(address);
        pool.setUsername(username);
        pool.setPassword(password);
        pool.addDataSourceProperty("socket_timeout", String.valueOf(StatisticsDatabase.READ_TIMEOUT.toMillis()));
        JdbcTemplate jdbc = new JdbcTemplate(pool);
        jdbc.setQueryTimeout((int) StatisticsDatabase.READ_TIMEOUT.toSeconds());
        NamedParameterJdbcTemplate clickHouse = new NamedParameterJdbcTemplate(jdbc);
        JdbcTemplate useJdbc = new JdbcTemplate(mysql);
        useJdbc.setQueryTimeout(USE_TIMEOUT_SECONDS);
        TransactionTemplate useTransaction = new TransactionTemplate(new DataSourceTransactionManager(mysql));
        useTransaction.setTimeout(USE_TIMEOUT_SECONDS);
        StatisticsResultUses uses = new StatisticsResultUses(useJdbc, useTransaction, clickHouse);
        return new StatisticsDatabase(clickHouse, singleSendPool(address, username, password), uses);
    }

    @Bean
    public StatisticsLoadMetrics statisticsLoadMetrics(StatisticsDatabase database) {
        return new StatisticsLoadMetrics(database::loadState,
                task -> Thread.ofVirtual().name("statistics-load-state").start(task), Clock.systemUTC());
    }

    private static HikariDataSource singleSendPool(String address, String username, String password) {
        SingleSendDataSource source = new SingleSendDataSource(address, username, password,
                Duration.ofMillis(CONNECTION_TIMEOUT_MILLIS), StatisticsDatabase.READ_TIMEOUT);
        source.setDriverClassName(DRIVER);
        HikariDataSource pool = pool("payment-statistics");
        pool.setDataSource(source);
        return pool;
    }

    private static HikariDataSource pool(String name) {
        HikariDataSource pool = new HikariDataSource();
        pool.setPoolName(name);
        pool.setMaximumPoolSize(5);
        pool.setMinimumIdle(0);
        pool.setInitializationFailTimeout(-1);
        pool.setConnectionTimeout(CONNECTION_TIMEOUT_MILLIS);
        return pool;
    }
}
