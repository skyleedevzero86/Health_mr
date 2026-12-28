package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.clickhouse.client.api.Client;
import com.clickhouse.client.api.ClientConfigProperties;
import com.clickhouse.client.api.ClientFaultCause;
import com.clickhouse.client.api.query.QuerySettings;
import com.clickhouse.jdbc.ConnectionImpl;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SingleSendDataSourceTest {

    private static final String QUERY_ID = "11111111-1111-1111-1111-111111111111-1";

    private final List<String> arrived = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private int status;
    private String retryAfter;

    @BeforeEach
    void open() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::answer);
        server.start();
    }

    @AfterEach
    void close() {
        server.stop(0);
    }

    @ParameterizedTest
    @CsvSource({"429,", "429,SOON", "429,0", "429,1", "503,", "503,SOON", "503,0", "503,1"})
    @DisplayName("429 와 503 을 받아도 Retry-After 와 상관없이 같은 조회를 한 번만 보낸다")
    void sendsOnce(int code, String wait) throws SQLException {
        // given
        status = code;
        retryAfter = wait;

        // when
        send(new SingleSendDataSource(url(), "none", "", Duration.ofSeconds(3), Duration.ofSeconds(10)));

        // then
        assertThat(arrived).containsExactly(QUERY_ID);
    }

    @Test
    @DisplayName("드라이버가 만든 원래 접속은 503 을 받으면 같은 조회를 한 번 더 보낸다")
    void originalClientSendsTwice() throws SQLException {
        // given
        status = 503;

        // when
        send(new DriverManagerDataSource(url(), "none", ""));

        // then
        assertThat(arrived).containsExactly(QUERY_ID, QUERY_ID);
    }

    @Test
    @DisplayName("다른 주소로 가라는 답을 받아도 조회를 다시 보내지 않는다")
    void doesNotFollowRedirect() throws SQLException {
        // given
        status = 307;

        // when
        try (Connection connection = new SingleSendDataSource(url(), "none", "", Duration.ofSeconds(3), Duration.ofSeconds(10)).getConnection()) {
            query(connection);
        } catch (SQLException | RuntimeException e) {
            assertThat(e).isNotNull();
        }

        // then
        assertThat(arrived).containsExactly(QUERY_ID);
    }

    @Test
    @DisplayName("전용 클라이언트로 바꾸지 못하면 원래 접속으로도 조회하지 않고 503 이며 만든 접속은 닫는다")
    void refusesWhenClientCannotBeReplaced() throws SQLException {
        // given
        String address = "jdbc:cannot-replace:none";
        ConnectionImpl original = mock(ConnectionImpl.class);
        when(original.unwrap(ConnectionImpl.class)).thenReturn(original);
        when(original.getClient()).thenReturn(mock(Client.class));
        Driver driver = mock(Driver.class);
        when(driver.acceptsURL(address)).thenReturn(true);
        when(driver.connect(eq(address), any())).thenReturn(original);
        DataSource shared = mock(DataSource.class);
        StatisticsResultUses uses = mock(StatisticsResultUses.class);
        DriverManager.registerDriver(driver);
        TenantContext.setTenantId("T001");
        try (HikariDataSource pool = new HikariDataSource()) {
            pool.setDataSource(new SingleSendDataSource(address, "none", "", Duration.ofSeconds(3), Duration.ofSeconds(10)));
            pool.setMinimumIdle(0);
            pool.setInitializationFailTimeout(-1);
            pool.setConnectionTimeout(500);
            StatisticsDatabase database = new StatisticsDatabase(new NamedParameterJdbcTemplate(new JdbcTemplate(shared)), pool, uses);
            StatisticsDeadline.start(Duration.ofSeconds(30));

            // when
            // then
            assertThatThrownBy(() -> database.paymentResult("기준")).asInstanceOf(type(BaseException.class))
                    .satisfies(error -> assertThat(error.getErrorCode().getStatus()).isEqualTo(503));
            assertThatThrownBy(() -> database.query("SELECT 1 WHERE intt_cd = :inttCd", LocalDate.EPOCH, LocalDate.EPOCH, (rs, rowNum) -> 1))
                    .asInstanceOf(type(BaseException.class))
                    .satisfies(error -> assertThat(error.getErrorCode().getStatus()).isEqualTo(503));
            verify(original, atLeastOnce()).getClient();
            verify(original, atLeastOnce()).close();
            verify(original, never()).prepareStatement(anyString());
            verify(uses, never()).register(any(), any(), anyLong());
            verifyNoInteractions(shared);
        } finally {
            StatisticsDeadline.clear();
            TenantContext.clear();
            DriverManager.deregisterDriver(driver);
        }
    }

    private void send(DataSource source) throws SQLException {
        try (Connection connection = source.getConnection()) {
            assertThatThrownBy(() -> query(connection)).isInstanceOf(SQLException.class);
        }
    }

    private static void query(Connection connection) throws SQLException {
        connection.unwrap(ConnectionImpl.class).setDefaultQuerySettings(new QuerySettings().setQueryId(QUERY_ID)
                .setOption(ClientConfigProperties.CLIENT_RETRY_ON_FAILURE.getKey(), EnumSet.of(ClientFaultCause.None)));
        connection.prepareStatement("SELECT 1").executeQuery();
    }

    private void answer(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
        arrived.add(String.valueOf(exchange.getRequestHeaders().getFirst("X-ClickHouse-Query-Id")));
        if (status == 307) {
            exchange.getResponseHeaders().add("Location", "/other");
        }
        if ("SOON".equals(retryAfter)) {
            exchange.getResponseHeaders().add("Retry-After",
                    DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.now().plusSeconds(1).atOffset(ZoneOffset.UTC)));
        } else if (retryAfter != null) {
            exchange.getResponseHeaders().add("Retry-After", retryAfter);
        }
        exchange.sendResponseHeaders(status, -1);
        exchange.close();
    }

    private String url() {
        return "jdbc:clickhouse://127.0.0.1:" + server.getAddress().getPort() + "/none";
    }
}
