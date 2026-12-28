package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.clickhouse.client.api.Client;
import com.clickhouse.client.api.ClientConfigProperties;
import com.clickhouse.client.api.ClientFaultCause;
import com.clickhouse.client.api.internal.ClickHouseLZ4OutputStream;
import com.clickhouse.client.api.query.QuerySettings;
import com.clickhouse.jdbc.ConnectionImpl;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariDataSource;
import net.jpountz.lz4.LZ4Factory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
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

    private static final String SAME = "X-ClickHouse-Query-Id: SAME\r\n";
    private static final String CHUNKED = "Transfer-Encoding: chunked\r\n";
    private static final byte[] LAST_CHUNK = "0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] HEADER = {1, 1, 'n', 5, 'U', 'I', 'n', 't', '8'};
    private static final byte[] ROWS = {7, 8, 9};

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

    @ParameterizedTest
    @CsvSource({"200,", "200,OTHER", "202,SAME", "307,"})
    @DisplayName("본문이 온전해도 상태가 200 이 아니거나 조회 번호가 없거나 다르면 503 이고 사용 중 표시를 남긴다")
    void rejectsUnprovenAnswer(int code, String answerId) throws IOException {
        // given
        String id = answerId == null ? "" : "X-ClickHouse-Query-Id: " + answerId + "\r\n";
        byte[] body = join(block(HEADER), block(ROWS));

        // when
        // then
        assertMarkRemains(code, id + length(body.length), body);
    }

    @ParameterizedTest
    @EnumSource(Cut.class)
    @DisplayName("조회 번호가 맞아도 본문이 비었거나 도중에 끊겨 일부만 오면 503 이고 사용 중 표시를 남긴다")
    void keepsMarkWhenAnswerIsCut(Cut cut) throws IOException {
        // given
        byte[] header = block(HEADER);
        byte[] rows = block(ROWS);
        byte[] whole = join(header, rows);

        // when
        // then
        switch (cut) {
            case NO_ANSWER -> assertMarkRemains(0, "", new byte[0]);
            case HEAD_ONLY -> assertMarkRemains(200, SAME + length(whole.length), new byte[0]);
            case EMPTY_LENGTH -> assertMarkRemains(200, SAME + length(0), new byte[0]);
            case EMPTY_CHUNKED -> assertMarkRemains(200, SAME + CHUNKED, LAST_CHUNK);
            case LENGTH_IN_BLOCK -> assertMarkRemains(200, SAME + length(whole.length), Arrays.copyOf(whole, whole.length - 3));
            case LENGTH_AFTER_HEADER -> assertMarkRemains(200, SAME + length(whole.length), header);
            case LENGTH_AFTER_ROWS -> assertMarkRemains(200, SAME + length(whole.length + rows.length), whole);
            case CHUNKED_AFTER_HEADER -> assertMarkRemains(200, SAME + CHUNKED, chunk(header));
            case CHUNKED_AFTER_ROWS -> assertMarkRemains(200, SAME + CHUNKED, chunk(whole));
            case CHUNKED_IN_CHUNK -> assertMarkRemains(200, SAME + CHUNKED, Arrays.copyOf(chunk(whole), whole.length));
            case UNKNOWN_END -> assertMarkRemains(200, SAME + "Connection: close\r\n", whole);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("같은 조회 번호가 붙은 200 답을 끝까지 받으면 자료를 주고 조회가 끝난 것으로 본다")
    void trustsWholeAnswerWithSameQueryId(boolean chunked) throws IOException {
        // given
        byte[] whole = join(block(HEADER), block(ROWS));
        StatisticsUse use = new StatisticsUse();
        List<Integer> rows = new ArrayList<>();

        // when
        Throwable failure = askRaw(use, rows, 200, SAME + (chunked ? CHUNKED : length(whole.length)),
                chunked ? join(chunk(whole), LAST_CHUNK) : whole);

        // then
        assertThat(failure).isNull();
        assertThat(rows).containsExactly(7, 8, 9);
        assertThat(arrived).hasSize(1);
        assertThat(use.open()).isEmpty();
    }

    private void assertMarkRemains(int code, String headers, byte[] body) throws IOException {
        StatisticsUse use = new StatisticsUse();
        Throwable failure = askRaw(use, new ArrayList<>(), code, headers, body);
        assertThat(failure).asInstanceOf(type(BaseException.class))
                .satisfies(error -> assertThat(error.getErrorCode().getStatus()).isEqualTo(503));
        assertThat(arrived).hasSize(1);
        assertThat(use.open()).containsExactlyElementsOf(arrived);
    }

    private Throwable askRaw(StatisticsUse use, List<Integer> rows, int code, String headers, byte[] body) throws IOException {
        try (ServerSocket raw = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            Thread.ofVirtual().start(() -> {
                while (!raw.isClosed()) {
                    try (Socket socket = raw.accept()) {
                        String request = readRequest(socket.getInputStream());
                        String id = request.lines().filter(line -> line.toLowerCase(Locale.ROOT).startsWith("x-clickhouse-query-id:"))
                                .map(line -> line.substring(line.indexOf(':') + 1).trim()).findFirst().orElse("없음");
                        arrived.add(id);
                        if (code > 0) {
                            String head = "HTTP/1.1 " + code + " Answer\r\n" + headers.replace("SAME", id) + "\r\n";
                            socket.getOutputStream().write(join(head.getBytes(StandardCharsets.ISO_8859_1), body));
                            socket.getOutputStream().flush();
                        }
                    } catch (IOException e) {
                        if (!raw.isClosed()) {
                            throw new UncheckedIOException(e);
                        }
                    }
                }
            });
            return queryThroughDatabase(use, rows, "jdbc:clickhouse://127.0.0.1:" + raw.getLocalPort() + "/none");
        }
    }

    private static String readRequest(InputStream input) throws IOException {
        StringBuilder request = new StringBuilder();
        while (request.indexOf("\r\n0\r\n\r\n") < 0) {
            int next = input.read();
            if (next < 0) {
                throw new IOException("요청이 끝나기 전에 끊겼습니다");
            }
            request.append((char) next);
        }
        return request.toString();
    }

    private static String length(int size) {
        return "Content-Length: " + size + "\r\n";
    }

    private static byte[] chunk(byte[] data) {
        return join(join((Integer.toHexString(data.length) + "\r\n").getBytes(StandardCharsets.ISO_8859_1), data), "\r\n".getBytes(StandardCharsets.ISO_8859_1));
    }

    private static byte[] block(byte[] data) throws IOException {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (ClickHouseLZ4OutputStream output = new ClickHouseLZ4OutputStream(packed, LZ4Factory.safeInstance().fastCompressor(), 1024)) {
            output.write(data);
        }
        return packed.toByteArray();
    }

    private static byte[] join(byte[] first, byte[] second) {
        byte[] joined = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, joined, first.length, second.length);
        return joined;
    }

    private enum Cut {
        NO_ANSWER, HEAD_ONLY, EMPTY_LENGTH, EMPTY_CHUNKED, LENGTH_IN_BLOCK, LENGTH_AFTER_HEADER, LENGTH_AFTER_ROWS,
        CHUNKED_AFTER_HEADER, CHUNKED_AFTER_ROWS, CHUNKED_IN_CHUNK, UNKNOWN_END
    }

    private Throwable queryThroughDatabase(StatisticsUse use, List<Integer> rows, String address) {
        TenantContext.setTenantId("T001");
        try {
            StatisticsDatabase database = new StatisticsDatabase(new NamedParameterJdbcTemplate(new JdbcTemplate(mock(DataSource.class))),
                    new SingleSendDataSource(address, "none", "", Duration.ofSeconds(3), Duration.ofSeconds(10)), mock(StatisticsResultUses.class));
            StatisticsDeadline.start(Duration.ofSeconds(30));
            StatisticsDeadline.current().use(use);
            return catchThrowable(() -> rows.addAll(database.query("SELECT 1 WHERE intt_cd = :inttCd", LocalDate.EPOCH, LocalDate.EPOCH, (rs, rowNum) -> rs.getInt(1))));
        } finally {
            StatisticsDeadline.clear();
            TenantContext.clear();
        }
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
