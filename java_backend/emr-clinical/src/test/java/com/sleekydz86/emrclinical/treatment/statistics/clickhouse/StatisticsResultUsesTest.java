package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.clickhouse.client.api.ClientConfigProperties;
import com.clickhouse.client.api.ClientFaultCause;
import com.clickhouse.client.api.ServerException;
import com.clickhouse.client.api.query.QuerySettings;
import com.clickhouse.jdbc.ConnectionImpl;
import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.tenant.TenantContext;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.net.ConnectException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StatisticsResultUsesTest {

    private static final String SQL = "SELECT 1 FROM analytics_payment_daily_r%d WHERE intt_cd = :inttCd";
    private static final String REMOVE = "DELETE FROM statistics_result_use";
    private static final String ENDING = "UPDATE statistics_result_use";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

    private final JdbcTemplate mysql = mock(JdbcTemplate.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final NamedParameterJdbcTemplate checker = mock(NamedParameterJdbcTemplate.class);
    private final StatisticsResultUses uses = new StatisticsResultUses(mysql, new TransactionTemplate(transactions), checker);

    private final DataSource dataSource = mock(DataSource.class);
    private final DataSource shared = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final ConnectionImpl driver = mock(ConnectionImpl.class);
    private final PreparedStatement statement = mock(PreparedStatement.class);
    private final QuerySettings before = new QuerySettings();
    private final List<QuerySettings> settings = new ArrayList<>();
    private final StatisticsDatabase database =
            new StatisticsDatabase(new NamedParameterJdbcTemplate(new JdbcTemplate(shared)), dataSource, uses);

    @BeforeEach
    void setUp() throws SQLException {
        TenantContext.setTenantId("T001");
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(connection.unwrap(ConnectionImpl.class)).thenReturn(driver);
        when(driver.getDefaultQuerySettings()).thenReturn(before);
        doAnswer(call -> settings.add(call.getArgument(0))).when(driver).setDefaultQuerySettings(any());
        when(statement.executeQuery()).thenAnswer(call -> result(7));
        when(mysql.queryForList(contains("statistics_cleanup_gate"), eq(String.class), any())).thenReturn(List.of("기준"));
        StatisticsDeadline.start(Duration.ofSeconds(30));
    }

    @AfterEach
    void clear() {
        StatisticsDeadline.clear();
        TenantContext.clear();
        uses.close();
    }

    @Test
    @DisplayName("문을 잡고 닫힌 번호인지 본 뒤 등록을 저장하고 나서야 결과 번호를 돌려준다")
    void registersBeforeAnswering() {
        // given
        InOrder order = inOrder(mysql, transactions);

        // when
        StatisticsResult result = database.paymentResult("기준");

        // then
        assertThat(result.number()).isEqualTo(7);
        assertThat(result.reflection()).isEqualTo(new StatisticsReflection(
                LocalDateTime.ofInstant(Instant.ofEpochSecond(1798349460L), ZoneId.systemDefault()), true));
        order.verify(mysql).queryForList(contains("FROM statistics_cleanup_gate WHERE basis = ? FOR SHARE NOWAIT"), eq(String.class), eq("기준"));
        order.verify(mysql).queryForList(contains("FROM statistics_result_cleanup WHERE result_no = ? FOR SHARE"), eq(Long.class), eq(7L));
        order.verify(mysql).update(startsWith("INSERT INTO statistics_result_use"), any(), eq(7L), any(), any(), any());
        order.verify(transactions).commit(any());
    }

    @Test
    @DisplayName("고른 번호가 닫혔으면 등록하지 않고 번호를 한 번 다시 고른다")
    void picksAgainWhenClosed() throws SQLException {
        // given
        when(statement.executeQuery()).thenAnswer(call -> result(7)).thenAnswer(call -> result(8));
        when(mysql.queryForList(contains("statistics_result_cleanup"), eq(Long.class), eq(7L))).thenReturn(List.of(7L));

        // when
        StatisticsResult result = database.paymentResult("기준");

        // then
        assertThat(result.number()).isEqualTo(8);
        verify(mysql, never()).update(startsWith("INSERT"), any(), eq(7L), any(), any(), any());
        verify(mysql).update(startsWith("INSERT"), any(), eq(8L), any(), any(), any());
    }

    @Test
    @DisplayName("다시 고른 번호도 닫혔으면 등록하지 않고 503 이다")
    void refusesWhenStillClosed() throws SQLException {
        // given
        when(mysql.queryForList(contains("statistics_result_cleanup"), eq(Long.class), any())).thenReturn(List.of(7L));

        // when
        // then
        assertUnavailable(() -> database.paymentResult("기준"));
        verify(statement, times(2)).executeQuery();
        verify(mysql, never()).update(startsWith("INSERT"), any(Object[].class));
    }

    @Test
    @DisplayName("정리 문의 줄이 없거나 MySQL 에 닿지 못하거나 저장의 답을 받지 못하면 503 이다")
    void refusesWithoutConfirmedRegistration() {
        // given
        when(mysql.queryForList(contains("statistics_cleanup_gate"), eq(String.class), any()))
                .thenReturn(List.of())
                .thenThrow(new DataAccessResourceFailureException("끊김"))
                .thenReturn(List.of("기준"));

        // when
        // then
        assertUnavailable(() -> database.paymentResult("기준"));
        assertUnavailable(() -> database.paymentResult("기준"));
        doThrow(new TransactionSystemException("답을 받지 못함")).when(transactions).commit(any());
        assertUnavailable(() -> database.paymentResult("기준"));
        StatisticsDeadline.clear();
        verify(mysql, timeout(3_000)).update(startsWith(REMOVE), any(Object.class));
    }

    @Test
    @DisplayName("정리하는 쪽이 문을 쥐고 있으면 접속을 돌려주고 잠시 뒤 다시 잡으며 끝내 못 잡으면 503 이다")
    void triesGateAgainWithoutHoldingConnection() {
        // given
        org.springframework.jdbc.UncategorizedSQLException held = new org.springframework.jdbc.UncategorizedSQLException(
                "문 잡기", null, new SQLException("문이 잠김", "HY000", 3572));
        when(mysql.queryForList(contains("statistics_cleanup_gate"), eq(String.class), any()))
                .thenThrow(held).thenReturn(List.of("기준")).thenThrow(held);

        // when
        StatisticsResult result = database.paymentResult("기준");

        // then
        assertThat(result.number()).isEqualTo(7);
        verify(transactions).rollback(any());
        verify(transactions).commit(any());
        assertUnavailable(() -> database.paymentResult("기준"));
        verify(mysql).update(startsWith("INSERT"), any(Object[].class));
        verify(transactions, times(21)).rollback(any());
    }

    @Test
    @DisplayName("공개한 결과가 없으면 등록하지 않고 503 이다")
    void refusesWithoutResult() throws SQLException {
        // given
        when(statement.executeQuery()).thenReturn(mock(ResultSet.class));

        // when
        // then
        assertUnavailable(() -> database.paymentResult("기준"));
        StatisticsDeadline.clear();
        verify(mysql, after(300).never()).queryForList(anyString(), eq(String.class), any());
        verify(mysql, never()).update(anyString(), any(Object.class));
    }

    @Test
    @DisplayName("요청의 시간 제한 밖에서는 수납 결과를 고르지 않는다")
    void refusesOutsideDeadline() {
        // given
        StatisticsDeadline.clear();

        // when
        // then
        assertThatThrownBy(() -> database.paymentResult("기준")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("조회마다 표시 번호로 시작하는 조회 번호를 붙이고 재시도를 끄며 끝나면 접속 설정을 되돌린다")
    void sendsOnceWithOwnQueryId() {
        // given
        StatisticsResult result = database.paymentResult("기준");
        settings.clear();

        // when
        database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1);
        database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1);

        // then
        assertThat(settings).hasSize(4);
        assertThat(settings.get(0).getQueryId()).matches("[0-9a-f-]{36}-1");
        assertThat(settings.get(2).getQueryId()).isEqualTo(settings.get(0).getQueryId().replaceAll("-1$", "-2"));
        assertThat(settings.get(0).getAllSettings()).containsEntry(
                ClientConfigProperties.CLIENT_RETRY_ON_FAILURE.getKey(), Set.of(ClientFaultCause.None));
        assertThat(settings.get(1)).isSameAs(before);
        assertThat(settings.get(3)).isSameAs(before);
    }

    @Test
    @DisplayName("수납 통계는 재전송을 끈 전용 접속만 쓰고 시간 제한이 없는 다른 통계는 원래 접속만 쓰며 설정을 건드리지 않는다")
    void separatesConnections() throws SQLException {
        // given
        StatisticsResult result = database.paymentResult("기준");
        database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1);
        verifyNoInteractions(shared);
        StatisticsDeadline.clear();
        settings.clear();
        Connection other = mock(Connection.class);
        when(shared.getConnection()).thenReturn(other);
        when(other.prepareStatement(anyString())).thenReturn(statement);

        // when
        database.query(SQL.formatted(7), DAY, DAY, (rs, rowNum) -> 1);

        // then
        verify(dataSource, times(2)).getConnection();
        verify(other, never()).unwrap(any());
        assertThat(settings).isEmpty();
    }

    @Test
    @DisplayName("조회를 끝까지 읽은 요청의 표시는 요청이 끝난 뒤에 지운다")
    void removesAfterRequest() {
        // given
        StatisticsResult result = database.paymentResult("기준");
        database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1);
        verify(mysql, never()).update(startsWith(REMOVE), any(Object.class));

        // when
        StatisticsDeadline.clear();

        // then
        verify(mysql, timeout(3_000)).update(startsWith(REMOVE), any(Object.class));
        verify(mysql, never()).update(startsWith(ENDING), any(Object.class), any(Object.class));
    }

    @Test
    @DisplayName("요청이 끝나도 뒤늦게 도는 작업이 있으면 그 작업까지 끝난 뒤에 지운다")
    void waitsForLateWork() throws InterruptedException {
        // given
        CountDownLatch go = new CountDownLatch(1);
        StatisticsDeadline.start(Duration.ofMillis(700));
        database.paymentResult("기준");
        assertUnavailable(() -> StatisticsDeadline.within(() -> {
            try {
                return go.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }));

        // when
        StatisticsDeadline.clear();

        // then
        verify(mysql, after(300).never()).update(startsWith(REMOVE), any(Object.class));
        go.countDown();
        verify(mysql, timeout(3_000)).update(startsWith(REMOVE), any(Object.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("ClickHouse 가 오류로 답했거나 접속이 거절된 조회는 끝난 것으로 본다")
    void removesWhenAnsweredOrRefused(boolean answered) throws SQLException {
        // given
        StatisticsResult result = database.paymentResult("기준");
        Exception cause = answered ? new ServerException(159, "시간 초과", 500) : new ConnectException("거절");
        when(statement.executeQuery()).thenThrow(new SQLException("실패", cause));

        // when
        assertUnavailable(() -> database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1));
        StatisticsDeadline.clear();

        // then
        verify(mysql, timeout(3_000)).update(startsWith(REMOVE), any(Object.class));
    }

    @Test
    @DisplayName("제한 시간이 지난 뒤에 돌아온 답은 끝까지 받은 것으로 보지 않고 확인 대기로 남긴다")
    void keepsWhenAnswerCameAfterDeadline() throws Exception {
        // given
        CountDownLatch go = new CountDownLatch(1);
        StatisticsDeadline.start(Duration.ofMillis(700));
        StatisticsResult result = database.paymentResult("기준");
        ResultSet late = result(7);
        when(statement.executeQuery()).thenAnswer(call -> {
            go.await(10, TimeUnit.SECONDS);
            return late;
        });
        assertUnavailable(() -> database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1));

        // when
        StatisticsDeadline.clear();
        go.countDown();

        // then
        verify(mysql, timeout(3_000)).update(startsWith(ENDING), eq((Object) 1), any(Object.class));
        verify(mysql, never()).update(startsWith(REMOVE), any(Object.class));
    }

    @Test
    @DisplayName("답을 받지 못한 조회는 끝난 기록을 볼 때까지 남기고 본 뒤에만 지운다")
    void keepsUntilEndIsLogged() throws Exception {
        // given
        StatisticsResult result = database.paymentResult("기준");
        when(statement.executeQuery()).thenThrow(new SQLException("답이 끊김"));
        assertUnavailable(() -> database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1));
        String queryId = settings.get(2).getQueryId();
        doAnswer(call -> List.of())
                .doThrow(new DataAccessResourceFailureException("조회 기록을 읽지 못함"))
                .doAnswer(call -> ended(call.getArgument(2), "다른 조회"))
                .doAnswer(call -> ended(call.getArgument(2), queryId))
                .when(checker).query(contains("type != 'QueryStart'"), any(SqlParameterSource.class), any(RowMapper.class));

        // when
        StatisticsDeadline.clear();
        verify(mysql, timeout(3_000)).update(startsWith(ENDING), eq((Object) 1), eq((Object) queryId.replaceAll("-1$", "")));
        uses.settleWaiting();
        uses.settleWaiting();
        uses.settleWaiting();

        // then
        verify(mysql, never()).update(startsWith(REMOVE), any(Object.class));
        uses.settleWaiting();
        verify(mysql).update(startsWith(REMOVE), eq((Object) queryId.replaceAll("-1$", "")));
    }

    @Test
    @DisplayName("빨리 돌아온 답이라도 ClickHouse 가 한 답이 아니면 끝난 것으로 보지 않는다")
    void doesNotTrustQuickAnswer() throws SQLException {
        // given
        StatisticsResult result = database.paymentResult("기준");
        when(statement.executeQuery()).thenThrow(new SQLException("실패", new ServerException(0, "너무 많은 요청", 429)));

        // when
        long started = System.nanoTime();
        assertUnavailable(() -> database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1));
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(900));
        StatisticsDeadline.clear();

        // then
        verify(mysql, timeout(3_000)).update(startsWith(ENDING), eq((Object) 1), any(Object.class));
        verify(mysql, never()).update(startsWith(REMOVE), any(Object.class));
    }

    @Test
    @DisplayName("ClickHouse 의 오류 번호가 없는 503 은 ClickHouse 가 끝냈다는 근거가 아니라서 표시를 남긴다")
    void keepsWhenAnswerIsNotFromClickHouse() throws SQLException {
        // given
        StatisticsResult result = database.paymentResult("기준");
        when(statement.executeQuery()).thenThrow(new SQLException("실패", new ServerException(0, "중간에서 답함", 503)));

        // when
        assertUnavailable(() -> database.query(SQL.formatted(result.number()), DAY, DAY, (rs, rowNum) -> 1));
        StatisticsDeadline.clear();

        // then
        verify(mysql, timeout(3_000)).update(startsWith(ENDING), eq((Object) 1), any(Object.class));
        verify(mysql, never()).update(startsWith(REMOVE), any(Object.class));
    }

    @Test
    @DisplayName("표시를 지우다 실패하면 남겨 두고 다시 지운다")
    void removesAgainAfterFailure() {
        // given
        database.paymentResult("기준");
        when(mysql.update(startsWith(REMOVE), any(Object.class)))
                .thenThrow(new DataAccessResourceFailureException("끊김")).thenReturn(1);

        // when
        StatisticsDeadline.clear();
        verify(mysql, timeout(3_000)).update(startsWith(REMOVE), any(Object.class));
        uses.settleWaiting();
        uses.settleWaiting();

        // then
        verify(mysql, times(2)).update(startsWith(REMOVE), any(Object.class));
    }

    private static ResultSet result(long number) throws SQLException {
        ResultSet row = mock(ResultSet.class);
        when(row.next()).thenReturn(true, false);
        when(row.getLong("result_no")).thenReturn(number);
        when(row.getLong("reflected")).thenReturn(1798349460L);
        when(row.getLong("checked")).thenReturn(1798349761L);
        return row;
    }

    private static List<Object> ended(RowMapper<?> mapper, String queryId) throws SQLException {
        ResultSet row = mock(ResultSet.class);
        when(row.getString("query_id")).thenReturn(queryId);
        return List.of(mapper.mapRow(row, 0));
    }

    private static void assertUnavailable(ThrowingCallable work) {
        assertThatThrownBy(work).asInstanceOf(type(BaseException.class))
                .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATISTICS_UNAVAILABLE));
    }
}
