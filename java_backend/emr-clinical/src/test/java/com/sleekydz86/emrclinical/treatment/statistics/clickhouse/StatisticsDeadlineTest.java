package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.tenant.TenantContext;
import com.zaxxer.hikari.HikariDataSource;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StatisticsDeadlineTest {

    private static final String SQL = "SELECT 1 FROM analytics_payment_daily_r7 WHERE intt_cd = :inttCd";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

    private final DataSource dataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final PreparedStatement statement = mock(PreparedStatement.class);
    private final StatisticsDatabase database = new StatisticsDatabase(new NamedParameterJdbcTemplate(new JdbcTemplate(dataSource)), dataSource, mock(StatisticsResultUses.class));

    @BeforeEach
    void setUp() throws Exception {
        TenantContext.setTenantId("T001");
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(connection.unwrap(com.clickhouse.jdbc.ConnectionImpl.class)).thenReturn(mock(com.clickhouse.jdbc.ConnectionImpl.class));
        when(statement.executeQuery()).thenReturn(mock(ResultSet.class));
    }

    @AfterEach
    void clear() {
        StatisticsDeadline.clear();
        TenantContext.clear();
    }

    @Test
    @DisplayName("남은 시간은 단계마다 새로 주지 않고 요청 하나에서 이어서 줄어든다")
    void sharesOneLimitAcrossSteps() {
        // given
        StatisticsDeadline.start(Duration.ofMillis(600));

        // when
        String first = StatisticsDeadline.within(() -> pause(400, "첫 단계"));

        // then
        assertThat(first).isEqualTo("첫 단계");
        assertExceeded(() -> StatisticsDeadline.within(() -> pause(400, "둘째 단계")));
    }

    @Test
    @DisplayName("제한을 넘기면 바로 503 으로 알리고 하던 작업의 스레드는 중단시키지 않는다")
    void answersWithoutInterruptingWork() throws InterruptedException {
        // given
        CountDownLatch finished = new CountDownLatch(1);
        AtomicBoolean interrupted = new AtomicBoolean();
        StatisticsDeadline.start(Duration.ofMillis(200));

        // when
        long started = System.nanoTime();
        assertExceeded(() -> StatisticsDeadline.within(() -> {
            try {
                Thread.sleep(1_000);
            } catch (InterruptedException e) {
                interrupted.set(true);
            }
            finished.countDown();
            return "";
        }));

        // then
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(900));
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(interrupted).isFalse();
    }

    @Test
    @DisplayName("답을 기다리는 조회가 제한을 넘기면 그 접속을 닫아 읽기를 끊고 다음 요청에는 새 접속을 준다")
    void closesConnectionOfRunningQuery() throws Exception {
        // given
        CountDownLatch closed = new CountDownLatch(1);
        CountDownLatch released = new CountDownLatch(1);
        Connection next = mock(Connection.class);
        PreparedStatement nextStatement = mock(PreparedStatement.class);
        when(connection.isValid(org.mockito.ArgumentMatchers.anyInt())).thenReturn(true);
        when(next.isValid(org.mockito.ArgumentMatchers.anyInt())).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(connection, next);
        when(next.prepareStatement(anyString())).thenReturn(nextStatement);
        when(next.unwrap(com.clickhouse.jdbc.ConnectionImpl.class)).thenReturn(mock(com.clickhouse.jdbc.ConnectionImpl.class));
        when(nextStatement.executeQuery()).thenReturn(mock(ResultSet.class));
        doAnswer(call -> {
            closed.countDown();
            return null;
        }).when(connection).close();
        when(statement.executeQuery()).thenAnswer(call -> {
            closed.await(10, TimeUnit.SECONDS);
            released.countDown();
            throw new java.sql.SQLException("닫힌 접속");
        });
        try (HikariDataSource pool = new HikariDataSource()) {
            pool.setDataSource(dataSource);
            pool.setMaximumPoolSize(1);
            pool.setMinimumIdle(0);
            pool.setInitializationFailTimeout(-1);
            StatisticsDatabase pooled = new StatisticsDatabase(new NamedParameterJdbcTemplate(new JdbcTemplate(mock(DataSource.class))), pool, mock(StatisticsResultUses.class));
            StatisticsDeadline.start(Duration.ofMillis(1_500));

            // when
            assertExceeded(() -> pooled.query(SQL, DAY, DAY, (rs, rowNum) -> 1));

            // then
            assertThat(released.await(5, TimeUnit.SECONDS)).isTrue();
            StatisticsDeadline.start(Duration.ofSeconds(10));
            assertThat(pooled.query(SQL, DAY, DAY, (rs, rowNum) -> 1)).isEmpty();
            verify(next).prepareStatement(anyString());
        }
    }

    @Test
    @DisplayName("이미 만료된 요청은 접속도 빌리지 않는다")
    void doesNotTouchDatabaseAfterLimit() {
        // given
        StatisticsDeadline.start(Duration.ofMillis(20));
        pause(60, "");

        // when
        // then
        assertExceeded(() -> database.query(SQL, DAY, DAY, (rs, rowNum) -> 1));
        assertExceeded(() -> database.paymentResult("기준"));
        assertExceeded(StatisticsDeadline::check);
        verifyNoInteractions(dataSource);
    }

    @Test
    @DisplayName("접속을 기다리다 만료되면 조회문을 보내지 않는다")
    void doesNotSendQueryWhenConnectionCameLate() throws Exception {
        // given
        CountDownLatch returned = new CountDownLatch(1);
        when(dataSource.getConnection()).thenAnswer(call -> {
            long until = System.nanoTime() + Duration.ofMillis(400).toNanos();
            while (System.nanoTime() < until) {
                Thread.onSpinWait();
            }
            return connection;
        });
        doAnswer(call -> {
            returned.countDown();
            return null;
        }).when(connection).close();
        StatisticsDeadline.start(Duration.ofMillis(150));

        // when
        assertExceeded(() -> database.query(SQL, DAY, DAY, (rs, rowNum) -> 1));

        // then
        assertThat(returned.await(5, TimeUnit.SECONDS)).isTrue();
        verify(connection, never()).prepareStatement(anyString());
    }

    @Test
    @DisplayName("남은 시간과 읽기 제한 10초 가운데 짧은 쪽을 조회문에 실어 ClickHouse 도 함께 멈추게 한다")
    void sendsShorterLimitToServer() throws Exception {
        // given
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        StatisticsDeadline.start(Duration.ofSeconds(30));

        // when
        List<Integer> rows = database.query(SQL, DAY, DAY, (rs, rowNum) -> 1);
        StatisticsDeadline.start(Duration.ofSeconds(5));
        database.query(SQL, DAY, DAY, (rs, rowNum) -> 1);

        // then
        assertThat(rows).isEmpty();
        verify(connection, times(2)).prepareStatement(sql.capture());
        assertThat(sql.getAllValues().getFirst()).endsWith("SETTINGS max_execution_time = 10.0");
        assertThat(sql.getValue()).startsWith("SELECT 1 FROM analytics_payment_daily_r7 WHERE intt_cd = ? SETTINGS max_execution_time = ");
        assertThat(Double.parseDouble(sql.getValue().replaceAll(".* = ", ""))).isBetween(1.0, 5.0);
        verify(connection, times(2)).close();
    }

    @Test
    @DisplayName("제한을 정하지 않은 다른 통계의 조회문은 그대로다")
    void leavesOtherStatisticsAlone() throws Exception {
        // given
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);

        // when
        database.query(SQL, DAY, DAY, (rs, rowNum) -> 1);
        Thread worker = StatisticsDeadline.within(Thread::currentThread);

        // then
        verify(connection).prepareStatement(sql.capture());
        assertThat(sql.getValue()).doesNotContain("SETTINGS");
        assertThat(worker).isSameAs(Thread.currentThread());
    }

    @Test
    @DisplayName("작업이 접속을 돌려준 뒤에 제한을 넘기면 풀에 돌아간 접속을 닫지 않는다")
    void keepsReturnedConnection() throws Exception {
        // given
        HikariDataSource pool = mock(HikariDataSource.class);
        CountDownLatch returning = new CountDownLatch(1);
        when(pool.getConnection()).thenReturn(connection);
        doAnswer(call -> {
            returning.countDown();
            Thread.sleep(700);
            return null;
        }).when(connection).close();
        StatisticsDatabase pooled = new StatisticsDatabase(new NamedParameterJdbcTemplate(new JdbcTemplate(mock(DataSource.class))), pool, mock(StatisticsResultUses.class));
        StatisticsDeadline.start(Duration.ofMillis(400));

        // when
        assertExceeded(() -> pooled.query(SQL, DAY, DAY, (rs, rowNum) -> 1));

        // then
        assertThat(returning.getCount()).isZero();
        verify(connection).close();
        verify(pool, never()).evictConnection(connection);
    }

    @Test
    @DisplayName("제한을 넘겨 끝낸 오류에는 원인이 시간 초과임을 남긴다")
    void keepsCauseAfterLimit() {
        // given
        StatisticsDeadline.start(Duration.ofMillis(300));

        // when
        // then
        assertThatThrownBy(() -> StatisticsDeadline.within(() -> pause(1_000, "")))
                .isInstanceOf(BaseException.class).hasCauseInstanceOf(java.util.concurrent.TimeoutException.class);
    }

    @Test
    @DisplayName("제한 안에서 난 오류는 원래 오류 그대로 알린다")
    void keepsOriginalFailure() {
        // given
        AtomicBoolean ran = new AtomicBoolean();
        StatisticsDeadline.start(Duration.ofSeconds(30));

        // when
        // then
        assertThatThrownBy(() -> StatisticsDeadline.within(() -> {
            ran.set(true);
            throw new IllegalStateException("원래 오류");
        })).isInstanceOf(IllegalStateException.class).hasMessage("원래 오류");
        assertThat(ran).isTrue();
    }

    private static void assertExceeded(ThrowingCallable work) {
        assertThatThrownBy(work).asInstanceOf(type(BaseException.class)).satisfies(error -> {
            assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATISTICS_UNAVAILABLE);
            assertThat(error.getMessage()).contains("제한 시간");
        });
    }

    private static String pause(long millis, String answer) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return answer;
    }
}
