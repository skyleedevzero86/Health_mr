package com.sleekydz86.core.ai.store;

import com.sleekydz86.core.ai.AiBlockReason;
import com.sleekydz86.core.ai.AiBudgetLedger;
import com.sleekydz86.core.ai.AiCallException;
import com.sleekydz86.core.ai.AiCallOutcome;
import com.sleekydz86.core.ai.AiControlGate;
import com.sleekydz86.core.ai.AiDataPolicy;
import com.sleekydz86.core.ai.AiErrorKind;
import com.sleekydz86.core.ai.AiGateway;
import com.sleekydz86.core.ai.AiMetrics;
import com.sleekydz86.core.ai.AiPromptMasker;
import com.sleekydz86.core.ai.AiProperties;
import com.sleekydz86.core.ai.AiProvider;
import com.sleekydz86.core.ai.AiResult;
import com.sleekydz86.core.ai.AiSource;
import com.sleekydz86.core.ai.AiTask;
import com.sleekydz86.core.ai.AiTextClient;
import com.sleekydz86.core.ai.job.AiJobRunService;
import com.sleekydz86.core.ai.job.AiJobRunner;
import com.sleekydz86.core.ai.job.AiReviewItemService;
import com.sleekydz86.core.ai.ops.AiOpsScheduler;
import com.sleekydz86.core.ai.ops.AiPayloads;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class AiStoreMySqlIntegrationTest {

    private static final Path MIGRATIONS = Path.of("..", "db", "mysql", "migration");
    private static final List<String> AI_MIGRATIONS = List.of(
            "V6__Create_ai_control_table.sql",
            "V7__Create_ai_budget_usage_table.sql",
            "V8__Create_ai_call_record_table.sql",
            "V9__Create_ai_job_run_table.sql",
            "V10__Create_ai_review_item_table.sql");

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("health_mr_ai")
            .withUsername("test")
            .withPassword("test");

    private static HikariDataSource serverA;
    private static HikariDataSource serverB;

    private AiProperties properties;

    @BeforeAll
    static void migrate() throws IOException {
        serverA = pool("server-a");
        serverB = pool("server-b");
        JdbcTemplate jdbc = new JdbcTemplate(serverA);
        for (int round = 0; round < 2; round++) {
            for (String file : AI_MIGRATIONS) {
                runScript(jdbc, Files.readString(MIGRATIONS.resolve(file), StandardCharsets.UTF_8));
            }
        }
    }

    @AfterAll
    static void closePools() {
        serverA.close();
        serverB.close();
    }

    @BeforeEach
    void clean() {
        JdbcTemplate jdbc = new JdbcTemplate(serverA);
        for (String table : List.of("ai_control", "ai_budget_usage", "ai_call_record", "ai_job_run",
                "ai_review_item")) {
            jdbc.update("DELETE FROM " + table);
        }
        properties = new AiProperties();
        properties.getAnthropic().setInputWonPerMillionTokens(new BigDecimal("1500"));
        properties.getAnthropic().setOutputWonPerMillionTokens(new BigDecimal("7500"));
        properties.getOpenai().setInputWonPerMillionTokens(new BigDecimal("1500"));
        properties.getOpenai().setOutputWonPerMillionTokens(new BigDecimal("7500"));
        properties.getResilience().setRetryBackoff(Duration.ofMillis(10));
    }

    @Test
    @DisplayName("마이그레이션 다섯 개는 두 번 실행해도 오류 없이 표를 만든다")
    void migrationsAreRepeatable() {
        // given
        JdbcTemplate jdbc = new JdbcTemplate(serverA);

        // when
        List<String> tables = jdbc.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = DATABASE() AND table_name LIKE 'ai\\_%' ORDER BY table_name", String.class);

        // then
        assertThat(tables).containsExactly("ai_budget_usage", "ai_call_record", "ai_control", "ai_job_run",
                "ai_review_item");
    }

    @Test
    @DisplayName("서버 두 대가 동시에 비용을 잡아도 일 한도를 넘지 않는다")
    void concurrentReservationsNeverExceedDailyLimit() throws Exception {
        // given
        JdbcAiBudgetLedger ledgerA = ledger(serverA, new SimpleMeterRegistry());
        JdbcAiBudgetLedger ledgerB = ledger(serverB, new SimpleMeterRegistry());
        BigDecimal each = new BigDecimal("100");
        List<Callable<AiBudgetLedger.Reservation>> calls = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            JdbcAiBudgetLedger ledger = i % 2 == 0 ? ledgerA : ledgerB;
            calls.add(() -> ledger.reserve("r", AiTask.HEALTH_PROBE, AiSource.SYNTHETIC_HEALTH_PROBE,
                    AiProvider.ANTHROPIC, each));
        }

        // when
        List<AiBudgetLedger.Reservation> results = runTogether(calls);

        // then
        long granted = results.stream().filter(AiBudgetLedger.Reservation::granted).count();
        assertThat(granted).isEqualTo(10);
        assertThat(results.stream().filter(r -> r.blockReason() == AiBlockReason.BUDGET_EXCEEDED).count())
                .isEqualTo(14);
        BigDecimal reserved = new JdbcTemplate(serverA).queryForObject(
                "SELECT reserved_won FROM ai_budget_usage WHERE period_key = ?", BigDecimal.class, ledgerA.dayKey());
        assertThat(reserved).isEqualByComparingTo("1000");
        assertThat(countRecords("RESERVED")).isEqualTo(10);
        assertThat(countRecords("BLOCKED")).isEqualTo(14);
    }

    @Test
    @DisplayName("월 한도가 일 한도보다 먼저 차면 월 한도로 막는다")
    void monthlyLimitAlsoApplies() {
        // given
        properties.getBudget().setMonthlyLimitWon(new BigDecimal("150"));
        JdbcAiBudgetLedger ledger = ledger(serverA, new SimpleMeterRegistry());

        // when
        AiBudgetLedger.Reservation first = ledger.reserve("r1", AiTask.HEALTH_PROBE, null, AiProvider.ANTHROPIC,
                new BigDecimal("100"));
        AiBudgetLedger.Reservation second = ledger.reserve("r2", AiTask.HEALTH_PROBE, null, AiProvider.ANTHROPIC,
                new BigDecimal("100"));

        // then
        assertThat(first.granted()).isTrue();
        assertThat(second.blockReason()).isEqualTo(AiBlockReason.BUDGET_EXCEEDED);
        BigDecimal dayReserved = new JdbcTemplate(serverA).queryForObject(
                "SELECT reserved_won FROM ai_budget_usage WHERE period_key = ?", BigDecimal.class, ledger.dayKey());
        assertThat(dayReserved).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("정산하면 예약이 실제 금액으로 바뀌고 남은 한도가 늘어나며 80퍼센트 지표가 오른다")
    void settlementReplacesReservation() {
        // given
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        JdbcAiBudgetLedger ledger = ledger(serverA, registry);
        AiBudgetLedger.Reservation reservation = ledger.reserve("r", AiTask.HEALTH_PROBE, null,
                AiProvider.ANTHROPIC, new BigDecimal("900"));

        // when
        ledger.settle(reservation.callId(), new BigDecimal("850"), 10, 5, 30, "SUCCESS");
        AiBudgetLedger.Reservation next = ledger.reserve("r2", AiTask.HEALTH_PROBE, null, AiProvider.ANTHROPIC,
                new BigDecimal("150"));

        // then
        Map<String, Object> usage = new JdbcTemplate(serverA).queryForMap(
                "SELECT used_won, reserved_won FROM ai_budget_usage WHERE period_key = ?", ledger.dayKey());
        assertThat((BigDecimal) usage.get("used_won")).isEqualByComparingTo("850");
        assertThat((BigDecimal) usage.get("reserved_won")).isEqualByComparingTo("150");
        assertThat(next.granted()).isTrue();
        assertThat(registry.get("emr.ai.budget.used.ratio").tag("period", "day").gauge().value())
                .isGreaterThanOrEqualTo(0.8);
    }

    @Test
    @DisplayName("서버가 멈춰 남은 오래된 예약은 예상 비용으로 정산해서 한도에서 사라지지 않게 한다")
    void staleReservationIsReclaimedAtEstimate() {
        // given
        JdbcAiBudgetLedger ledger = ledger(serverA, new SimpleMeterRegistry());
        AiBudgetLedger.Reservation reservation = ledger.reserve("r", AiTask.HEALTH_PROBE, null,
                AiProvider.ANTHROPIC, new BigDecimal("40"));
        new JdbcTemplate(serverA).update("UPDATE ai_call_record SET created_at = NOW(6) - INTERVAL 30 MINUTE "
                + "WHERE call_id = ?", reservation.callId());

        // when
        int reclaimed = ledger.reclaimStaleReservations();

        // then
        assertThat(reclaimed).isEqualTo(1);
        Map<String, Object> record = new JdbcTemplate(serverA).queryForMap(
                "SELECT status, outcome, actual_won FROM ai_call_record WHERE call_id = ?", reservation.callId());
        assertThat(record.get("status")).isEqualTo("SETTLED");
        assertThat(record.get("outcome")).isEqualTo("RECLAIMED");
        assertThat((BigDecimal) record.get("actual_won")).isEqualByComparingTo("40");
        Map<String, Object> usage = new JdbcTemplate(serverA).queryForMap(
                "SELECT used_won, reserved_won FROM ai_budget_usage WHERE period_key = ?", ledger.dayKey());
        assertThat((BigDecimal) usage.get("used_won")).isEqualByComparingTo("40");
        assertThat((BigDecimal) usage.get("reserved_won")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("사용 스위치는 기본이 꺼짐이고 한 서버에서 바꾸면 다른 서버도 바로 같은 값을 본다")
    void killSwitchIsConsistentAcrossServers() {
        // given
        JdbcAiControlGate gateA = new JdbcAiControlGate(new JdbcTemplate(serverA));
        JdbcAiControlGate gateB = new JdbcAiControlGate(new JdbcTemplate(serverB));

        // when
        AiControlGate.State initial = gateB.check(AiTask.HEALTH_PROBE, AiProvider.ANTHROPIC);
        gateA.upsert(JdbcAiControlGate.GLOBAL, true, "test", 1L);
        AiControlGate.State globalOnly = gateB.check(AiTask.HEALTH_PROBE, AiProvider.ANTHROPIC);
        gateA.upsert(JdbcAiControlGate.taskScope(AiTask.HEALTH_PROBE), true, "test", 1L);
        AiControlGate.State enabled = gateB.check(AiTask.HEALTH_PROBE, AiProvider.ANTHROPIC);
        gateA.upsert(JdbcAiControlGate.providerScope(AiProvider.ANTHROPIC), false, "test", 1L);
        AiControlGate.State providerOff = gateB.check(AiTask.HEALTH_PROBE, AiProvider.ANTHROPIC);
        AiControlGate.State otherProvider = gateB.check(AiTask.HEALTH_PROBE, AiProvider.OPENAI);
        gateA.upsert(JdbcAiControlGate.GLOBAL, false, "stop", 1L);
        AiControlGate.State globalOff = gateB.check(AiTask.HEALTH_PROBE, AiProvider.OPENAI);

        // then
        assertThat(initial).isEqualTo(AiControlGate.State.DISABLED);
        assertThat(globalOnly).isEqualTo(AiControlGate.State.DISABLED);
        assertThat(enabled).isEqualTo(AiControlGate.State.ENABLED);
        assertThat(providerOff).isEqualTo(AiControlGate.State.DISABLED);
        assertThat(otherProvider).isEqualTo(AiControlGate.State.ENABLED);
        assertThat(globalOff).isEqualTo(AiControlGate.State.DISABLED);
    }

    @Test
    @DisplayName("스위치 표를 읽지 못하면 켜짐으로 보지 않는다")
    void unreadableSwitchIsUnavailable() {
        // given
        JdbcTemplate jdbc = new JdbcTemplate(serverA);
        JdbcAiControlGate gate = new JdbcAiControlGate(jdbc);
        gate.upsert(JdbcAiControlGate.GLOBAL, true, "test", 1L);
        gate.upsert(JdbcAiControlGate.taskScope(AiTask.HEALTH_PROBE), true, "test", 1L);
        jdbc.execute("RENAME TABLE ai_control TO ai_control_moved");

        try {
            // when
            AiControlGate.State state = gate.check(AiTask.HEALTH_PROBE, AiProvider.ANTHROPIC);

            // then
            assertThat(state).isEqualTo(AiControlGate.State.UNAVAILABLE);
        } finally {
            jdbc.execute("RENAME TABLE ai_control_moved TO ai_control");
        }
    }

    @Test
    @DisplayName("서버 두 대가 같은 작업과 구간을 동시에 맡으려 하면 한 번만 맡고 끝난 작업은 다시 돌지 않는다")
    void sameJobRunsOnceAcrossServers() throws Exception {
        // given
        AiJobRunService runA = new AiJobRunService(new JdbcTemplate(serverA), properties);
        AiJobRunService runB = new AiJobRunService(new JdbcTemplate(serverB), properties);
        List<Callable<Optional<AiJobRunService.JobClaim>>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            AiJobRunService service = i % 2 == 0 ? runA : runB;
            calls.add(() -> service.claim("NIGHTLY", "2026-12-16"));
        }

        // when
        List<Optional<AiJobRunService.JobClaim>> claims = runTogether(calls);
        AiJobRunService.JobClaim winner = claims.stream().flatMap(Optional::stream).findFirst().orElseThrow();
        boolean completed = runA.complete(winner, 3);
        Optional<AiJobRunService.JobClaim> again = runB.claim("NIGHTLY", "2026-12-16");

        // then
        assertThat(claims.stream().filter(Optional::isPresent).count()).isEqualTo(1);
        assertThat(completed).isTrue();
        assertThat(again).isEmpty();
        assertThat(new JdbcTemplate(serverA).queryForObject("SELECT COUNT(*) FROM ai_job_run", Integer.class))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("작업 중 서버가 멈추면 만료 뒤 다른 서버가 다시 맡고 멈췄던 서버는 결과를 덮어쓰지 못한다")
    void crashedRunIsReclaimedAfterLease() {
        // given
        AiJobRunService runA = new AiJobRunService(new JdbcTemplate(serverA), properties);
        AiJobRunService runB = new AiJobRunService(new JdbcTemplate(serverB), properties);
        AiJobRunService.JobClaim crashed = runA.claim("NIGHTLY", "2026-12-17").orElseThrow();

        // when
        Optional<AiJobRunService.JobClaim> beforeExpiry = runB.claim("NIGHTLY", "2026-12-17");
        new JdbcTemplate(serverA).update("UPDATE ai_job_run SET lease_until = NOW(6) - INTERVAL 1 SECOND "
                + "WHERE run_id = ?", crashed.runId());
        AiJobRunService.JobClaim retried = runB.claim("NIGHTLY", "2026-12-17").orElseThrow();
        boolean lateWrite = runA.complete(crashed, 99);
        boolean newWrite = runB.complete(retried, 4);

        // then
        assertThat(beforeExpiry).isEmpty();
        assertThat(retried.attempt()).isEqualTo(2);
        assertThat(lateWrite).isFalse();
        assertThat(newWrite).isTrue();
        assertThat(new JdbcTemplate(serverA).queryForObject("SELECT result_count FROM ai_job_run WHERE run_id = ?",
                Integer.class, retried.runId())).isEqualTo(4);
    }

    @Test
    @DisplayName("실패한 작업은 정한 횟수까지만 다시 맡는다")
    void failedRunRetriesUpToMaxAttempts() {
        // given
        AiJobRunner runner = new AiJobRunner(new AiJobRunService(new JdbcTemplate(serverA), properties));
        AtomicInteger executions = new AtomicInteger();

        // when
        List<AiJobRunner.Result> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            results.add(runner.run("FLAKY", "2026-12-18", claim -> {
                executions.incrementAndGet();
                throw new IllegalStateException("boom");
            }));
        }

        // then
        assertThat(results).containsExactly(AiJobRunner.Result.FAILED, AiJobRunner.Result.FAILED,
                AiJobRunner.Result.FAILED, AiJobRunner.Result.SKIPPED);
        assertThat(executions.get()).isEqualTo(3);
        Map<String, Object> row = new JdbcTemplate(serverA).queryForMap(
                "SELECT status, attempt, error_code FROM ai_job_run WHERE job_name = 'FLAKY'");
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(((Number) row.get("attempt")).intValue()).isEqualTo(3);
        assertThat(row.get("error_code")).isEqualTo("IllegalStateException");
    }

    @Test
    @DisplayName("같은 점검 결과는 한 번만 쌓이고 동시에 승인해도 한 명만 판단한다")
    void reviewItemsAreIdempotentAndDecidedOnce() throws Exception {
        // given
        AiReviewItemService reviewA = new AiReviewItemService(new JdbcTemplate(serverA), new AiPromptMasker());
        AiReviewItemService reviewB = new AiReviewItemService(new JdbcTemplate(serverB), new AiPromptMasker());
        boolean first = reviewA.record("RULE", "PAYMENT", 7L, "설명", "2026-12-16");
        boolean duplicate = reviewB.record("RULE", "PAYMENT", 7L, "설명", "2026-12-17");
        long itemId = new JdbcTemplate(serverA).queryForObject("SELECT item_id FROM ai_review_item", Long.class);
        List<Callable<Boolean>> calls = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            AiReviewItemService service = i % 2 == 0 ? reviewA : reviewB;
            long userId = i + 1;
            calls.add(() -> service.decide(itemId, true, userId, "확인"));
        }

        // when
        List<Boolean> decisions = runTogether(calls);

        // then
        assertThat(first).isTrue();
        assertThat(duplicate).isFalse();
        assertThat(decisions.stream().filter(Boolean::booleanValue).count()).isEqualTo(1);
        assertThat(reviewA.countPending()).isZero();
        assertThatThrownBy(() -> reviewA.decide(itemId, false, 1L, "연락처 010-1234-5678"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(reviewA.record("RULE", "PAYMENT", 8L, "연락처 010-1234-5678", "w")).isTrue();
        assertThat(new JdbcTemplate(serverA).queryForObject(
                "SELECT detail FROM ai_review_item WHERE target_id = 8", String.class)).doesNotContain("010-1234-5678");
    }

    @Test
    @DisplayName("모든 모델이 실패하면 호출 기록이 남고 잡아 둔 비용은 남지 않는다")
    void gatewayRecordsFailuresWithRealStores() {
        // given
        JdbcAiControlGate gate = new JdbcAiControlGate(new JdbcTemplate(serverA));
        gate.upsert(JdbcAiControlGate.GLOBAL, true, "test", 1L);
        gate.upsert(JdbcAiControlGate.taskScope(AiTask.HEALTH_PROBE), true, "test", 1L);
        JdbcAiBudgetLedger ledger = ledger(serverA, new SimpleMeterRegistry());
        AiGateway gateway = gateway(gate, ledger, failing(AiProvider.ANTHROPIC), failing(AiProvider.OPENAI));

        // when
        AiCallOutcome outcome = gateway.complete(AiPayloads.healthProbe());
        gate.upsert(JdbcAiControlGate.GLOBAL, false, "stop", 1L);
        AiCallOutcome stopped = gateway.complete(AiPayloads.healthProbe());

        // then
        assertThat(outcome.succeeded()).isFalse();
        assertThat(stopped.reason()).isEqualTo(AiBlockReason.KILL_SWITCH);
        assertThat(countRecords("SETTLED")).isEqualTo(4);
        assertThat(countRecords("RESERVED")).isZero();
        assertThat(new JdbcTemplate(serverA).queryForObject("SELECT COUNT(*) FROM ai_call_record "
                + "WHERE status = 'BLOCKED' AND outcome = 'KILL_SWITCH'", Integer.class)).isEqualTo(2);
        BigDecimal reserved = new JdbcTemplate(serverA).queryForObject(
                "SELECT reserved_won FROM ai_budget_usage WHERE period_key = ?", BigDecimal.class, ledger.dayKey());
        assertThat(reserved).isEqualByComparingTo("0");
        gateway.shutdown();
    }

    @Test
    @DisplayName("서버 두 대의 상태 확인이 같은 5분 구간에 겹쳐도 제공사 호출은 한 번만 나간다")
    void healthProbeRunsOncePerSlotAcrossServers() throws Exception {
        // given
        JdbcAiControlGate gate = new JdbcAiControlGate(new JdbcTemplate(serverA));
        gate.upsert(JdbcAiControlGate.GLOBAL, true, "test", 1L);
        gate.upsert(JdbcAiControlGate.taskScope(AiTask.HEALTH_PROBE), true, "test", 1L);
        AtomicInteger providerCalls = new AtomicInteger();
        AiTextClient counting = new AiTextClient() {
            @Override
            public AiProvider provider() {
                return AiProvider.ANTHROPIC;
            }

            @Override
            public AiResult complete(String systemPrompt, String userPrompt) {
                providerCalls.incrementAndGet();
                return new AiResult(AiProvider.ANTHROPIC, "OK", 3, 1, 2, 1);
            }
        };
        Clock fixed = Clock.fixed(java.time.Instant.parse("2026-12-16T03:02:00Z"), java.time.ZoneOffset.UTC);
        AiOpsScheduler schedulerA = scheduler(serverA, gate, fixed, counting);
        AiOpsScheduler schedulerB = scheduler(serverB, gate, fixed, counting);
        List<Callable<Boolean>> calls = List.of(
                () -> {
                    schedulerA.runHealthCheck();
                    return true;
                },
                () -> {
                    schedulerB.runHealthCheck();
                    return true;
                });

        // when
        runTogether(calls);

        // then
        assertThat(providerCalls.get()).isEqualTo(1);
        assertThat(new JdbcTemplate(serverA).queryForObject(
                "SELECT COUNT(*) FROM ai_job_run WHERE job_name = 'AI_HEALTH_PROBE'", Integer.class)).isEqualTo(1);
    }

    private AiOpsScheduler scheduler(HikariDataSource dataSource, AiControlGate gate, Clock clock,
            AiTextClient client) {
        JdbcAiBudgetLedger ledger = ledger(dataSource, new SimpleMeterRegistry());
        Map<AiProvider, AiTextClient> map = new EnumMap<>(AiProvider.class);
        map.put(client.provider(), client);
        AiGateway gateway = new AiGateway(map, properties, new AiDataPolicy(new AiPromptMasker()), gate, ledger,
                new AiMetrics(new SimpleMeterRegistry()), clock);
        AiJobRunner runner = new AiJobRunner(new AiJobRunService(new JdbcTemplate(dataSource), properties));
        return new AiOpsScheduler(gateway, gate, ledger, clock, runner, Duration.ofMinutes(5));
    }

    private AiGateway gateway(AiControlGate gate, JdbcAiBudgetLedger ledger, AiTextClient... clients) {
        Map<AiProvider, AiTextClient> map = new EnumMap<>(AiProvider.class);
        for (AiTextClient client : clients) {
            map.put(client.provider(), client);
        }
        return new AiGateway(map, properties, new AiDataPolicy(new AiPromptMasker()), gate, ledger,
                new AiMetrics(new SimpleMeterRegistry()), Clock.systemUTC());
    }

    private static AiTextClient failing(AiProvider provider) {
        return new AiTextClient() {
            @Override
            public AiProvider provider() {
                return provider;
            }

            @Override
            public AiResult complete(String systemPrompt, String userPrompt) {
                throw new AiCallException(AiErrorKind.SERVER_ERROR, 503, "down");
            }
        };
    }

    private JdbcAiBudgetLedger ledger(HikariDataSource dataSource, SimpleMeterRegistry registry) {
        return new JdbcAiBudgetLedger(new JdbcTemplate(dataSource),
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)), properties, Clock.systemUTC(),
                new AiMetrics(registry));
    }

    private static int countRecords(String status) {
        return new JdbcTemplate(serverA).queryForObject("SELECT COUNT(*) FROM ai_call_record WHERE status = ?",
                Integer.class, status);
    }

    private static <T> List<T> runTogether(List<Callable<T>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch ready = new CountDownLatch(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (Callable<T> call : calls) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return call.call();
            }));
        }
        ready.await(10, TimeUnit.SECONDS);
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get(30, TimeUnit.SECONDS));
        }
        pool.shutdownNow();
        return results;
    }

    private static HikariDataSource pool(String name) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setPoolName(name);
        dataSource.setJdbcUrl(MYSQL.getJdbcUrl());
        dataSource.setUsername(MYSQL.getUsername());
        dataSource.setPassword(MYSQL.getPassword());
        dataSource.setMaximumPoolSize(12);
        return dataSource;
    }

    private static void runScript(JdbcTemplate jdbc, String script) {
        StringBuilder statement = new StringBuilder();
        for (String line : script.split("\\R")) {
            if (line.trim().startsWith("--")) {
                continue;
            }
            statement.append(line).append('\n');
            if (line.trim().endsWith(";")) {
                jdbc.execute(statement.toString().trim().replaceAll(";$", ""));
                statement.setLength(0);
            }
        }
    }
}
