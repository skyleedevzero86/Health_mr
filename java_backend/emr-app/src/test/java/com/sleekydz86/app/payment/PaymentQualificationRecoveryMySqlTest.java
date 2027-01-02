package com.sleekydz86.app.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.app.testsupport.StatisticsLoad;
import com.sleekydz86.core.config.PrefixedStringRedisSerializer;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.testsupport.ClickHouseTarget;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.core.testsupport.RedisTarget;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {EmrApplication.class, PaymentQualificationRecoveryMySqlTest.RedisWiring.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "app.scheduling.enabled=false",
                "rate-limit.per-user=1000000", "rate-limit.per-institution=1000000", "token-revocation.check-timeout=20s"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledOnMySqlTarget
class PaymentQualificationRecoveryMySqlTest {

    private static final String HOME = "T001";
    private static final String OTHER = "T002";
    private static final String BLOCKED = "자격 정보를 확인하지 못해 아직 수납할 수 없습니다. 잠시 뒤 다시 시도해 주세요.";
    private static final String DECIDED = "자격을 확인해 금액을 다시 계산했습니다.";
    private static final String NOT_SHOWN = "화면에서 확인한 금액이 없어 수납하지 않았습니다.";
    private static final String CHANGED = "화면에서 확인한 금액과 지금 금액이 달라 수납하지 않았습니다.";
    private static final String CHECK_AGAIN = notice(DECIDED, "10,000원", "10,000원");
    private static final String CHECK_ADDED = notice(DECIDED, "20,000원", "20,000원");
    private static final String COMPLETE = "수납 완료";
    private static final String PART = "일부 수납";
    private static final String PART_DONE = "결제 정보를 수정했습니다.";
    private static final String COMPLETED = "결제 완료 처리를 마쳤습니다.";
    private static final String ALREADY = "이미 처리된 수납입니다.";
    private static final String LOOKUP_FAILED = "400 자격 정보 조회 실패";
    private static final String NOT_CALCULATED = "400 자격 정보를 확인하지 못해 금액을 계산할 수 없습니다. 잠시 뒤 다시 시도해 주세요.";
    private static final String GENERAL_ONLY = "200 건강보험 일반 의료급여 없음 기초생활수급 없음";
    private static final String NOTHING = "200 건강보험 없음 의료급여 없음 기초생활수급 없음";
    private static final String SHARED = "200 총액 50000 본인부담 10000 보험 40000";
    private static final String FULL = "200 총액 50000 본인부담 50000 보험 0";
    private static final String HEALTH_TYPE_BLANK = typeGuide("건강보험", "종류가 비어 있어", "일반과 의원과 약국");
    private static final String HEALTH_TYPE_UNSUPPORTED = typeGuide("건강보험", "지원하지 않는 종류로 조회되어", "일반과 의원과 약국");
    private static final String ASSISTANCE_TYPE_BLANK = typeGuide("의료급여", "종류가 비어 있어", "1종과 2종");
    private static final String ASSISTANCE_TYPE_UNSUPPORTED = typeGuide("의료급여", "지원하지 않는 종류로 조회되어", "1종과 2종");
    private static final String OLD_ABSENCE = "{\"@class\":\"com.sleekydz86.finance.qualification.dto.AllQualificationsResponse\",\"patientNo\":%d,"
            + "\"healthInsurance\":{\"@class\":\"com.sleekydz86.finance.qualification.dto.HealthInsuranceResponse\",\"eligible\":false,\"type\":null,"
            + "\"insuranceNumber\":null,\"insuranceCompany\":null},\"medicalAssistance\":{\"@class\":"
            + "\"com.sleekydz86.finance.qualification.dto.MedicalAssistanceResponse\",\"eligible\":false,\"type\":null,\"assistanceNumber\":null},"
            + "\"basicLivelihood\":{\"@class\":\"com.sleekydz86.finance.qualification.dto.BasicLivelihoodResponse\",\"eligible\":false,"
            + "\"type\":null,\"recipientNumber\":null}}";

    private static final Ledger UNDECIDED = new Ledger("UNPAID", 50_000L, null, null, null, 0L, "PENDING", List.of());
    private static final Ledger RECALCULATED = new Ledger("UNPAID", 50_000L, 10_000L, 40_000L, 10_000L, 0L, "RESOLVED", List.of());
    private static final Ledger ADDED = new Ledger("UNPAID", 100_000L, 20_000L, 80_000L, 20_000L, 0L, "RESOLVED", List.of());
    private static final Ledger ADDED_PAID_ONCE = new Ledger("PAID", 100_000L, 20_000L, 80_000L, 0L, 20_000L, "RESOLVED", List.of("COLLECT:20000:CASH"));
    private static final Ledger PAID_ONCE = new Ledger("PAID", 50_000L, 10_000L, 40_000L, 0L, 10_000L, "RESOLVED", List.of("COLLECT:10000:CASH"));
    private static final Ledger KNOWN = new Ledger("UNPAID", 50_000L, 10_000L, 40_000L, 10_000L, 0L, null, List.of());
    private static final Ledger KNOWN_PART = new Ledger("PARTIAL", 50_000L, 10_000L, 40_000L, 7_000L, 3_000L, null, List.of("COLLECT:3000:CASH"));
    private static final Ledger KNOWN_PAID = new Ledger("PAID", 50_000L, 10_000L, 40_000L, 0L, 10_000L, null, List.of("COLLECT:10000:CASH"));

    private static final String UNPAID_ONLY = "status=UNPAID&amountUndecided=false";
    private static final String UNDECIDED_ONLY = "amountUndecided=true";

    private static final Reply GENERAL = typed("일반");
    private static final Reply UNFAMILIAR_TYPE = typed("특례");
    private static final Reply BLANK_TYPE = typed(" ");
    private static final Reply WITHOUT_TYPE = new Reply(200, "{\"eligible\":true}");
    private static final Reply NOT_ELIGIBLE = new Reply(200, "{\"eligible\":false}");
    private static final Reply NOT_FOUND = new Reply(404, "");
    private static final Reply BROKEN = new Reply(503, "");
    private static final Reply DENIED = new Reply(401, "");
    private static final Reply SILENT = new Reply(0, "");

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("payment_recovery")
            .withUsername("test")
            .withPassword("test");

    static final RedisTarget REDIS = RedisTarget.of("redis:7-alpine");

    static final ClickHouseTarget CLICKHOUSE = ClickHouseTarget.of("clickhouse/clickhouse-server:24.8");

    private static final QualificationDesk DESK = new QualificationDesk();
    private static final AtomicInteger PATIENTS = new AtomicInteger();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("qualification.mock-api-url", DESK::baseUrl);
        registry.add("CLICKHOUSE_URL", CLICKHOUSE::getJdbcUrl);
        registry.add("CLICKHOUSE_USER", CLICKHOUSE::getUsername);
        registry.add("CLICKHOUSE_PASSWORD", CLICKHOUSE::getPassword);
    }

    @TestConfiguration
    static class RedisWiring {
        @Bean
        RedisConnectionFactory redisConnectionFactory() {
            return new LettuceConnectionFactory(REDIS.configuration());
        }

        @Bean
        StringRedisTemplate stringRedisTemplate(RedisConnectionFactory factory) {
            StringRedisTemplate template = new StringRedisTemplate();
            template.setKeySerializer(new PrefixedStringRedisSerializer());
            template.setHashKeySerializer(new PrefixedStringRedisSerializer());
            template.setConnectionFactory(factory);
            template.afterPropertiesSet();
            return template;
        }
    }

    private record Ledger(String status, Long total, Long selfPay, Long insurance, Long remain, Long received, String lookup, List<String> receipts) {
    }

    private record Reply(int status, String body) {
    }

    private record Counts(long unpaid, long partial, long undecided, long paid) {
        Counts plus(long unpaid, long partial, long undecided, long paid) {
            return new Counts(this.unpaid + unpaid, this.partial + partial, this.undecided + undecided, this.paid + paid);
        }
    }

    private record Mix(String status, Long selfPay, Long remain, long unpaid, long partial, long undecided, long paid) {
    }

    @Value("${local.server.port}")
    private int serverPort;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private JdbcTemplate jdbc;
    private String doctor;
    private String cashier;

    @BeforeAll
    static void createSchemaAndStaff() throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            for (Path file : MigrationSql.newDatabase()) {
                if (Files.readAllLines(file).stream().anyMatch(line -> !line.isBlank() && !line.startsWith("--"))) {
                    ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(file), StandardCharsets.UTF_8));
                }
            }
            JdbcTemplate setup = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            for (String code : List.of(HOME, OTHER)) {
                setup.update("INSERT INTO institution (institution_code, institution_name, is_active, intt_cd) VALUES (?, ?, true, ?)",
                        code, code + " 병원", code);
            }
            staff(setup, "pay-doctor", "DOCTOR", HOME);
            staff(setup, "pay-cashier", "STAFF", HOME);
            staff(setup, "pay-reception", "STAFF", HOME);
            staff(setup, "pay-other-cashier", "STAFF", OTHER);
            staff(setup, "pay-admin", "ADMIN", HOME);
            setup.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                    + "SELECT intt_cd, id, 'PAYMENT_COMPLETE', 1, id, NOW(6), '수납 담당' FROM `user` WHERE login_id IN ('pay-cashier', 'pay-other-cashier') "
                    + "UNION ALL SELECT intt_cd, id, 'CASH_COLLECT', 1, id, NOW(6), '수납 담당' FROM `user` WHERE login_id = 'pay-cashier'");
            setup.update("INSERT INTO medical_type (medical_type_code, medical_type_name, medical_type_fee, is_active, intt_cd, coverage_kind) "
                    + "VALUES ('OUT-01', '외래 진찰', 50000, true, ?, 'COVERED'), ('OUT-02', '초음파 검사', 50000, true, ?, 'COVERED')", HOME, HOME);
        }
    }

    @AfterAll
    static void closeDesk() {
        DESK.refuse();
    }

    @BeforeEach
    void prepare() {
        jdbc = new JdbcTemplate(dataSource);
        doctor = token("pay-doctor");
        cashier = token("pay-cashier");
        DESK.refuse();
    }

    @Test
    @DisplayName("자격 조회가 끊기거나 오류면 수납이 막히고 정상으로 돌아오면 금액을 다시 계산해 보여 준 뒤 한 번만 완납된다")
    void blockedPaymentIsPaidOnceAfterLookupRecovers() throws Exception {
        // given
        Long treatment = startedTreatment("이가온");
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        awaitBlockedPayment(treatment, 1);
        assertThat(registerFee(treatment)).isEqualTo(201);
        Long payment = awaitBlockedPayment(treatment, 2);
        Ledger before = ledger(payment);

        // when
        HttpResponse<String> refused = complete(payment, cashier);
        Ledger afterRefused = ledger(payment);
        DESK.fail();
        HttpResponse<String> failed = complete(payment, cashier);
        Ledger afterFailed = ledger(payment);
        DESK.recover();
        HttpResponse<String> recalculated = complete(payment, cashier);
        Ledger afterRecalculated = ledger(payment);
        JsonNode shown = checkAmount(payment);
        HttpResponse<String> paid = complete(payment, cashier, shown);
        Ledger afterPaid = ledger(payment);
        List<HttpResponse<String>> repeated = List.of(complete(payment, cashier, shown), complete(payment, cashier));

        // then
        assertThat(before.status()).isEqualTo("UNPAID");
        assertThat(before.lookup()).isEqualTo("PENDING");
        assertThat(before.receipts()).isEmpty();
        assertAnswer(refused, 400, BLOCKED);
        assertThat(afterRefused).isEqualTo(before);
        assertAnswer(failed, 400, BLOCKED);
        assertThat(afterFailed).isEqualTo(before);
        assertAnswer(recalculated, 409, CHECK_AGAIN);
        assertThat(afterRecalculated).isEqualTo(RECALCULATED);
        assertThat(shown.path("paymentTotalAmount").asLong()).isEqualTo(50_000);
        assertThat(shown.path("paymentSelfPay").asLong()).isEqualTo(10_000);
        assertThat(shown.path("paymentStatus").asText()).isEqualTo("UNPAID");
        assertAnswer(paid, 200, COMPLETED);
        assertThat(afterPaid).isEqualTo(PAID_ONCE);
        for (HttpResponse<String> again : repeated) {
            assertAnswer(again, 200, ALREADY);
        }
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE treatment_id = ?", Integer.class, treatment)).isEqualTo(1);
    }

    @Test
    @DisplayName("조회가 안 되는 동안 만들어진 수납은 본인부담을 비워 두고 조회가 돌아오면 다시 물어 정한 금액으로 받으며 여러 번 동시에 눌러도 한 건이다")
    void undecidedAmountIsFilledAndCollectedOnce() throws Exception {
        // given
        Long treatment = startedTreatment("박누리");
        assertThat(registerFee(treatment)).isEqualTo(201);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitBlockedPayment(treatment, 1);
        Ledger waiting = ledger(payment);
        HttpResponse<String> blocked = complete(payment, cashier);
        DESK.recover();

        // when
        int asked = DESK.calls();
        HttpResponse<String> recalculated = complete(payment, cashier);
        asked = DESK.calls() - asked;
        Ledger afterRecalculated = ledger(payment);
        List<String> together = answers(sendTogether(5, completion(payment, cashier, checkAmount(payment))));

        // then
        assertThat(waiting).isEqualTo(UNDECIDED);
        assertAnswer(blocked, 400, BLOCKED);
        assertAnswer(recalculated, 409, CHECK_AGAIN);
        assertThat(asked).isEqualTo(3);
        assertThat(afterRecalculated).isEqualTo(RECALCULATED);
        assertThat(together).containsExactlyInAnyOrder("200 " + COMPLETED, "200 " + ALREADY, "200 " + ALREADY, "200 " + ALREADY, "200 " + ALREADY);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
    }

    @Test
    @DisplayName("수납 완료 권한이 없는 직원은 403 다른 병원 직원은 404 를 받고 자격 조회를 부르지 않으며 수납은 그대로다")
    void othersCannotCompleteOrTriggerLookup() throws Exception {
        // given
        Long treatment = startedTreatment("최다온");
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitBlockedPayment(treatment, 1);
        Ledger before = ledger(payment);
        DESK.recover();
        int calls = DESK.calls();

        // when
        int withoutPermission = complete(payment, token("pay-reception")).statusCode();
        int otherHospital = complete(payment, token("pay-other-cashier")).statusCode();

        // then
        assertThat(withoutPermission).isEqualTo(403);
        assertThat(otherHospital).isEqualTo(404);
        assertThat(DESK.calls()).isEqualTo(calls);
        assertThat(ledger(payment)).isEqualTo(before);
        assertThat(before.status()).isEqualTo("UNPAID");
        assertThat(before.lookup()).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("조회가 끊긴 채 수납이 만들어졌어도 조회가 돌아오면 저장값을 지우지 않고 자격은 건강보험 일반 본인부담은 10,000원으로 돌아온다")
    void failureDuringPaymentLeavesNoStoredAbsence() throws Exception {
        // given
        Long treatment = startedTreatment("정하람");
        assertThat(registerFee(treatment)).isEqualTo(201);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitBlockedPayment(treatment, 1);
        Long patient = patientOf(treatment);
        boolean storedWhileBlocked = isStored(patient);
        DESK.recover();

        // when
        List<String> recovered = List.of(qualification(patient), amount(treatment, patient));
        HttpResponse<String> recalculated = complete(payment, cashier);
        HttpResponse<String> paid = complete(payment, cashier, checkAmount(payment));
        List<String> afterPaid = List.of(qualification(patient), amount(treatment, patient));
        Long next = visit(patient);
        assertThat(registerFee(next)).isEqualTo(201);
        assertThat(finishTreatment(next)).isEqualTo(200);
        Ledger nextPayment = ledger(awaitPayment(next));

        // then
        assertThat(recovered).containsExactly(GENERAL_ONLY, SHARED);
        assertThat(storedWhileBlocked).isFalse();
        assertAnswer(recalculated, 409, CHECK_AGAIN);
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
        assertThat(afterPaid).containsExactly(GENERAL_ONLY, SHARED);
        assertThat(nextPayment).isEqualTo(KNOWN);
    }

    @Test
    @DisplayName("조회가 안 되는 동안 자격 조회와 금액 계산은 조회 실패로 답하고 아무것도 저장하지 않으며 조회가 돌아오면 바로 맞는 값을 준다")
    void lookupFailureIsReportedAndNeverStored() throws Exception {
        // given
        Long treatment = startedTreatment("윤소담");
        assertThat(registerFee(treatment)).isEqualTo(201);
        Long patient = patientOf(treatment);

        // when
        List<String> refused = List.of(qualification(patient), amount(treatment, patient), healthInsurance(patient));
        DESK.fail();
        List<String> failed = List.of(qualification(patient), amount(treatment, patient), healthInsurance(patient));
        DESK.answer(DENIED, DENIED, DENIED);
        List<String> denied = List.of(qualification(patient), amount(treatment, patient), healthInsurance(patient));
        boolean stored = isStored(patient);
        DESK.recover();
        List<String> recovered = List.of(qualification(patient), amount(treatment, patient), healthInsurance(patient));

        // then
        assertThat(refused).containsExactly(LOOKUP_FAILED, NOT_CALCULATED, "400 건강보험 자격 조회 실패");
        assertThat(failed).isEqualTo(refused);
        assertThat(denied).isEqualTo(refused);
        assertThat(stored).isFalse();
        assertThat(recovered).containsExactly(GENERAL_ONLY, SHARED, "200 건강보험 일반");
    }

    @Test
    @DisplayName("조회 서버가 답하지 않으면 계속 기다리지 않고 자격 조회와 금액 계산 모두 조회 실패로 답하며 저장하지 않는다")
    void silentServerEndsAsLookupFailure() throws Exception {
        // given
        Long treatment = startedTreatment("임새론");
        assertThat(registerFee(treatment)).isEqualTo(201);
        Long patient = patientOf(treatment);
        DESK.answer(SILENT, SILENT, SILENT);

        // when
        CompletableFuture<HttpResponse<String>> qualification = client.sendAsync(
                request(qualificationPath(patient), cashier).GET().build(), HttpResponse.BodyHandlers.ofString());
        CompletableFuture<HttpResponse<String>> amount = client.sendAsync(
                request(amountPath(treatment, patient), cashier).GET().build(), HttpResponse.BodyHandlers.ofString());
        List<String> shown = List.of(qualification(qualification.join()), amount(amount.join()));

        // then
        assertThat(shown).containsExactly(LOOKUP_FAILED, NOT_CALCULATED);
        assertThat(isStored(patient)).isFalse();
    }

    @Test
    @DisplayName("본인부담이 정해지지 않은 수납은 일부 수납도 막히고 조회가 돌아오면 정해진 금액에서 받은 만큼만 줄어들며 받기 전 금액을 보던 직원은 남은 금액을 다시 확인한 뒤에 나머지를 받는다")
    void undecidedAmountBlocksPartialPaymentUntilLookupRecovers() throws Exception {
        // given
        Long treatment = startedTreatment("문가람");
        assertThat(registerFee(treatment)).isEqualTo(201);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitBlockedPayment(treatment, 1);

        // when
        HttpResponse<String> blocked = collectPart(payment);
        Ledger afterBlocked = ledger(payment);
        DESK.recover();
        HttpResponse<String> recalculated = collectPart(payment);
        Ledger afterRecalculated = ledger(payment);
        JsonNode shown = checkAmount(payment);
        HttpResponse<String> collected = collectPart(payment, shown);
        Ledger afterCollected = ledger(payment);
        HttpResponse<String> toldToAnother = complete(payment, cashier, shown);
        HttpResponse<String> finished = complete(payment, cashier, latestAmount(toldToAnother));

        // then
        assertAnswer(blocked, 400, BLOCKED);
        assertThat(afterBlocked).isEqualTo(UNDECIDED);
        assertAnswer(recalculated, 409, CHECK_AGAIN);
        assertThat(afterRecalculated).isEqualTo(RECALCULATED);
        assertAnswer(collected, 200, PART_DONE);
        assertThat(afterCollected).isEqualTo(new Ledger("PARTIAL", 50_000L, 10_000L, 40_000L, 7_000L, 3_000L, "RESOLVED", List.of("COLLECT:3000:CASH")));
        assertAnswer(toldToAnother, 409, notice(CHANGED, "10,000원", "7,000원"));
        assertAnswer(finished, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(
                new Ledger("PAID", 50_000L, 10_000L, 40_000L, 0L, 10_000L, "RESOLVED", List.of("COLLECT:3000:CASH", "COLLECT:7000:CASH")));
    }

    @Test
    @DisplayName("본인부담이 정해지지 않은 수납은 상세와 목록에 빈 금액으로 나오고 환자별 미납에 나오지 않으며 환불은 거절되고 취소는 되며 취소한 뒤에는 완료도 일부 수납도 자격을 묻지 않고 거절한다")
    void undecidedAmountIsNeverShownAsFullCharge() throws Exception {
        // given
        Long treatment = startedTreatment("배라온");
        assertThat(registerFee(treatment)).isEqualTo(201);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitBlockedPayment(treatment, 1);
        Long patient = patientOf(treatment);
        String admin = token("pay-admin");

        // when
        JsonNode detail = json.readTree(get("/api/payment/" + payment, cashier).body()).path("data");
        JsonNode listed = json.readTree(get("/api/payment?patientNo=" + patient, cashier).body()).path("content").path(0);
        JsonNode unpaid = json.readTree(get("/api/payment/statistics/unpaid", cashier).body()).path("data").path("patientStatistics");
        HttpResponse<String> refunded = client.send(request("/api/payment/" + payment + "/refund", admin).header("X-Idempotency-Key", "refund-" + payment + "-1")
                .POST(HttpRequest.BodyPublishers.ofString("{\"refundAmount\":1000,\"refundMethod\":\"CASH\"}")).build(), HttpResponse.BodyHandlers.ofString());
        Ledger afterRefund = ledger(payment);
        HttpResponse<String> cancelled = post("/api/payment/" + payment + "/cancel", admin, "{\"cancelReason\":\"진료 정정\"}");
        DESK.recover();
        int calls = DESK.calls();
        List<String> afterCancel = List.of(answer(complete(payment, cashier)), answer(collectPart(payment)));

        // then
        for (JsonNode shown : List.of(detail, listed)) {
            assertThat(shown.path("paymentId").asLong()).isEqualTo(payment);
            assertThat(shown.path("paymentTotalAmount").asLong()).isEqualTo(50_000);
            assertThat(List.of(shown.path("paymentSelfPay"), shown.path("paymentInsuranceMoney"), shown.path("paymentRemainMoney"))).allMatch(JsonNode::isNull);
        }
        assertThat(unpaid.isObject()).isTrue();
        assertThat(unpaid.has("" + patient)).isFalse();
        assertAnswer(refunded, 400, "환불할 수 있는 금액이 없습니다.");
        assertThat(afterRefund).isEqualTo(UNDECIDED);
        assertAnswer(cancelled, 200, "결제를 취소했습니다.");
        assertThat(afterCancel).containsOnly("400 취소되거나 환불된 결제는 수납할 수 없습니다.");
        assertThat(DESK.calls()).isEqualTo(calls);
        assertThat(ledger(payment)).isEqualTo(new Ledger("CANCELLED", 50_000L, null, null, null, 0L, "PENDING", List.of()));
    }

    static Stream<Arguments> confirmedAbsence() {
        return Stream.of(
                Arguments.of("조회 서버가 해당하는 자격이 없다고 404 로 답함", NOT_FOUND),
                Arguments.of("조회 서버가 자격 여부를 아니라고 답함", NOT_ELIGIBLE));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("confirmedAbsence")
    @DisplayName("자격 없음이 실제로 확인되면 조회 실패와 달리 자격 없음으로 답하고 저장하며 수납을 막지 않고 전액을 한 번 받는다")
    void confirmedAbsenceIsStoredAndCollectedInFull(String answer, Reply none) throws Exception {
        // given
        Long treatment = startedTreatment("강다솜");
        assertThat(registerFee(treatment)).isEqualTo(201);
        Long patient = patientOf(treatment);
        DESK.answer(none, none, none);

        // when
        List<String> shown = List.of(qualification(patient), amount(treatment, patient));
        int asked = DESK.calls();
        String shownAgain = qualification(patient);
        int askedAgain = DESK.calls() - asked;
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitPayment(treatment);
        Ledger decided = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, checkAmount(payment));

        // then
        assertThat(shown).containsExactly(NOTHING, FULL);
        assertThat(shownAgain).isEqualTo(NOTHING);
        assertThat(askedAgain).isZero();
        assertThat(isStored(patient)).isTrue();
        assertThat(decided).isEqualTo(new Ledger("UNPAID", 50_000L, 50_000L, 0L, 50_000L, 0L, null, List.of()));
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(new Ledger("PAID", 50_000L, 50_000L, 0L, 0L, 50_000L, null, List.of("COLLECT:50000:CASH")));
    }

    static Stream<Arguments> unclearAnswers() {
        Reply withoutVerdict = new Reply(200, "{\"type\":\"일반\"}");
        Reply nullVerdict = new Reply(200, "{\"eligible\":null}");
        Reply textVerdict = new Reply(200, "{\"eligible\":\"true\"}");
        Reply withoutBody = new Reply(200, "");
        Reply absentWithNumber = new Reply(200, "{\"eligible\":false,\"type\":1}");
        Reply livelihoodWithNumber = new Reply(200, "{\"eligible\":true,\"type\":1}");
        Reply healthWithNumber = new Reply(200, "{\"eligible\":true,\"type\":1}");
        return Stream.of(
                Arguments.of("응답에 자격 여부가 없음", withoutVerdict, withoutVerdict, withoutVerdict),
                Arguments.of("자격 여부가 비어 있음", nullVerdict, nullVerdict, nullVerdict),
                Arguments.of("자격 여부가 참과 거짓이 아닌 글자로 옴", textVerdict, textVerdict, textVerdict),
                Arguments.of("성공으로 답했지만 본문이 없음", withoutBody, withoutBody, withoutBody),
                Arguments.of("건강보험은 답했지만 의료급여 조회만 실패함", GENERAL, BROKEN, NOT_FOUND),
                Arguments.of("건강보험은 답했지만 기초생활수급 응답에 자격 여부가 없음", GENERAL, NOT_FOUND, withoutVerdict),
                Arguments.of("자격이 없다고 답하면서 종류를 글자가 아닌 숫자로 보냄", absentWithNumber, NOT_FOUND, NOT_FOUND),
                Arguments.of("기초생활수급은 있다고 답했지만 종류를 글자가 아닌 숫자로 보냄", GENERAL, NOT_FOUND, livelihoodWithNumber),
                Arguments.of("의료급여 1종이라고 답했지만 건강보험 종류만 글자가 아닌 숫자로 보냄", healthWithNumber, typed("1종"), NOT_FOUND));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unclearAnswers")
    @DisplayName("자격을 확인할 수 없는 응답이면 자격 없음으로 보지 않고 조회 실패로 답하며 수납은 금액을 비워 둔 채 막힌다")
    void unclearAnswerIsNotTreatedAsAbsence(String answer, Reply health, Reply assistance, Reply livelihood) throws Exception {
        // given
        Long treatment = startedTreatment("서예솔");
        assertThat(registerFee(treatment)).isEqualTo(201);
        Long patient = patientOf(treatment);
        DESK.answer(health, assistance, livelihood);

        // when
        List<String> shown = List.of(qualification(patient), amount(treatment, patient));
        boolean stored = isStored(patient);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitPayment(treatment);
        Ledger waiting = ledger(payment);
        HttpResponse<String> blocked = complete(payment, cashier);

        // then
        assertThat(shown).containsExactly(LOOKUP_FAILED, NOT_CALCULATED);
        assertThat(stored).isFalse();
        assertThat(waiting).isEqualTo(UNDECIDED);
        assertAnswer(blocked, 400, BLOCKED);
        assertThat(ledger(payment)).isEqualTo(UNDECIDED);
    }

    @Test
    @DisplayName("조회가 돌아온 직후 완료 요청 다섯 개가 겹치면 모두 재확인 안내만 받고 직원이 금액을 확인한 뒤 새로 보낸 요청에서 한 번만 완납된다")
    void overlappingCompletionsOnlyAskToCheckAmount() throws Exception {
        // given
        Long payment = undecidedPayment("남하늘");
        DESK.hold();
        DESK.recover();

        // when
        List<CompletableFuture<HttpResponse<String>>> sent = sendTogether(5, completion(payment, cashier, null));
        DESK.awaitHeld(15);
        DESK.releaseHeld();
        List<String> together = answers(sent);
        int otherHospital = complete(payment, token("pay-other-cashier")).statusCode();
        Ledger afterTogether = ledger(payment);
        JsonNode shown = checkAmount(payment);
        HttpResponse<String> paid = complete(payment, cashier, shown);
        Ledger afterPaid = ledger(payment);
        List<String> repeated = answers(sendTogether(5, completion(payment, cashier, shown)));
        HttpResponse<String> repeatedByAnother = complete(payment, token("pay-admin"));

        // then
        assertThat(together).hasSize(5).containsOnly("409 " + CHECK_AGAIN);
        assertThat(otherHospital).isEqualTo(404);
        assertThat(afterTogether).isEqualTo(RECALCULATED);
        assertThat(shown.path("paymentSelfPay").asLong()).isEqualTo(10_000);
        assertAnswer(paid, 200, COMPLETED);
        assertThat(afterPaid).isEqualTo(PAID_ONCE);
        assertThat(repeated).hasSize(5).containsOnly("200 " + ALREADY);
        assertAnswer(repeatedByAnother, 200, ALREADY);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
    }

    @Test
    @DisplayName("금액을 확인하지 않은 채 재확인 안내보다 먼저 들어온 완료와 일부 수납 요청은 한참 뒤에 처리되더라도 돈을 받지 않고 같은 안내를 받는다")
    void requestReceivedBeforeNoticeNeverCollects() throws Exception {
        // given
        Long payment = undecidedPayment("노아름");
        String all = "{\"paymentMethod\":\"CASH\"}";
        String part = "{\"paymentAmount\":3000,\"paymentMethod\":\"CASH\"}";
        DESK.recover();
        Socket earlyComplete = startRequest("POST /api/payment/" + payment + "/complete", cashier, all);
        Socket earlyPart = startRequest("PUT /api/payment/" + payment, token("pay-admin"), part);
        Thread.sleep(300);

        // when
        List<String> told = List.of(answer(complete(payment, cashier)), answer(collectPart(payment)));
        JsonNode shown = checkAmount(payment);
        List<String> late = List.of(finishRequest(earlyComplete, all), finishRequest(earlyPart, part));
        Ledger afterLate = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, shown);

        // then
        assertThat(told).containsExactly("409 " + CHECK_AGAIN, "409 " + notice(NOT_SHOWN, "10,000원", "10,000원"));
        assertThat(late).allSatisfy(answer -> assertThat(answer).startsWith("HTTP/1.1 409").contains(notice(NOT_SHOWN, "10,000원", "10,000원")));
        assertThat(afterLate).isEqualTo(RECALCULATED);
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
    }

    @Test
    @DisplayName("금액을 확인하지 않은 요청은 로그인 확인에서 오래 기다렸다가 재확인 안내 뒤에 처리되어도 돈을 받지 않고 지금 금액을 안내받는다")
    void requestDelayedAtLoginCheckNeverCollects() throws Exception {
        // given
        Long payment = undecidedPayment("서도담");
        DESK.hold();
        DESK.recover();
        CompletableFuture<HttpResponse<String>> deciding = completeLater(payment);
        DESK.awaitHeld(3);

        // when
        CompletableFuture<HttpResponse<String>> delayed;
        String told;
        try (Connection blocker = MYSQL.adminConnection(); Statement statement = blocker.createStatement()) {
            statement.execute("LOCK TABLES token_revocation WRITE");
            delayed = completeLater(payment);
            await("먼저 들어온 요청이 로그인 확인에서 기다리지 않았다", "SELECT id FROM information_schema.processlist "
                    + "WHERE db = DATABASE() AND state = 'Waiting for table metadata lock'");
            DESK.releaseHeld();
            told = answer(deciding.join());
            Thread.sleep(1_200);
            statement.execute("UNLOCK TABLES");
        }
        String late = answer(delayed.join());
        Ledger afterLate = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, checkAmount(payment));

        // then
        assertThat(List.of(told, late)).containsExactly("409 " + CHECK_AGAIN, "409 " + notice(NOT_SHOWN, "10,000원", "10,000원"));
        assertThat(afterLate).isEqualTo(RECALCULATED);
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
    }

    @Test
    @DisplayName("금액을 확인한 뒤 진료비가 더해져 금액이 또 바뀌면 그대로 받지 않고 바뀐 금액을 다시 안내한다")
    void amountChangedAfterNoticeIsAskedAgain() throws Exception {
        // given
        Long payment = undecidedPayment("가람슬");
        DESK.recover();
        HttpResponse<String> told = complete(payment, cashier);
        JsonNode shown = checkAmount(payment);
        assertThat(registerFee(treatmentOf(payment), "OUT-02")).isEqualTo(201);
        await("더해진 진료비가 수납에 들어가지 않았다", "SELECT payment_id FROM payment WHERE payment_id = ? AND payment_self_pay = 20000", payment);

        // when
        HttpResponse<String> changed = complete(payment, cashier, shown);
        Ledger afterChanged = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, latestAmount(changed));

        // then
        assertThat(afterChanged).isEqualTo(ADDED);
        assertAnswer(told, 409, CHECK_AGAIN);
        assertAnswer(changed, 409, notice(CHANGED, "20,000원", "20,000원"));
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(ADDED_PAID_ONCE);
    }

    @Test
    @DisplayName("한 직원이 재확인 안내를 받았어도 금액을 확인하지 않은 다른 직원의 완료 요청은 돈을 받지 않고 그 직원에게 따로 안내한다")
    void noticeToOneStaffDoesNotCountForAnother() throws Exception {
        // given
        Long payment = undecidedPayment("도담솔");
        DESK.recover();

        // when
        HttpResponse<String> told = complete(payment, cashier);
        HttpResponse<String> another = complete(payment, token("pay-admin"));
        Ledger afterAnother = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, latestAmount(told));

        // then
        assertAnswer(told, 409, CHECK_AGAIN);
        assertAnswer(another, 409, notice(NOT_SHOWN, "10,000원", "10,000원"));
        assertThat(afterAnother).isEqualTo(RECALCULATED);
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
    }

    @Test
    @DisplayName("진료비가 더해지면서 금액이 저절로 정해졌어도 금액이 비어 있던 화면에서 보낸 완료 요청은 돈을 받지 않고 재확인 안내를 준다")
    void amountDecidedInBackgroundStillNeedsCheck() throws Exception {
        // given
        Long payment = undecidedPayment("마루한");
        Long treatment = treatmentOf(payment);
        DESK.recover();
        assertThat(registerFee(treatment, "OUT-02")).isEqualTo(201);
        await("진료비를 더해도 금액이 정해지지 않았다", "SELECT payment_id FROM payment WHERE payment_id = ? AND payment_self_pay = 20000", payment);
        Thread.sleep(1_200);

        // when
        HttpResponse<String> first = complete(payment, cashier);
        Ledger afterFirst = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, latestAmount(first));

        // then
        assertAnswer(first, 409, notice(NOT_SHOWN, "20,000원", "20,000원"));
        assertThat(afterFirst).isEqualTo(ADDED);
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(ADDED_PAID_ONCE);
    }

    @Test
    @DisplayName("겹친 요청 가운데 하나가 금액을 정한 뒤 다른 요청의 조회가 실패해도 정해진 금액을 되돌리지 않고 재확인 안내를 준다")
    void lateLookupFailureKeepsDecidedAmount() throws Exception {
        // given
        Long payment = undecidedPayment("류한별");
        DESK.hold();
        DESK.recover();
        CompletableFuture<HttpResponse<String>> slow = completeLater(payment);
        DESK.awaitHeld(3);
        DESK.letNewCallsThrough();

        // when
        HttpResponse<String> recalculated = complete(payment, cashier);
        DESK.fail();
        DESK.releaseHeld();
        HttpResponse<String> failedLate = slow.join();
        Ledger afterFailedLate = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, checkAmount(payment));

        // then
        assertAnswer(recalculated, 409, CHECK_AGAIN);
        assertAnswer(failedLate, 409, CHECK_AGAIN);
        assertThat(afterFailedLate).isEqualTo(RECALCULATED);
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
    }

    @Test
    @DisplayName("완료 요청이 금액을 정하는 동안 진료비가 더해져도 오류 없이 더해진 진료비까지 계산한 금액으로 정해진다")
    void feeAddedDuringDecisionIsIncluded() throws Exception {
        // given
        Long payment = undecidedPayment("마루한");
        Long treatment = treatmentOf(payment);
        DESK.hold();
        DESK.recover();
        CompletableFuture<HttpResponse<String>> deciding = completeLater(payment);
        DESK.awaitHeld(3);

        // when
        assertThat(registerFee(treatment, "OUT-02")).isEqualTo(201);
        DESK.awaitHeld(6);
        DESK.releaseHeld();
        HttpResponse<String> recalculated = deciding.join();
        await("더해진 진료비가 수납에 들어가지 않았다", "SELECT payment_id FROM payment WHERE payment_id = ? AND payment_self_pay = 20000", payment);
        Thread.sleep(500);

        // then
        assertAnswer(recalculated, 409, CHECK_ADDED);
        assertThat(ledger(payment)).isEqualTo(ADDED);
    }

    static Stream<Arguments> unknownTypes() {
        return Stream.of(
                Arguments.of("건강보험은 있지만 종류가 응답에 없음", WITHOUT_TYPE, NOT_FOUND,
                        "200 건강보험 종류 모름 의료급여 없음 기초생활수급 없음", HEALTH_TYPE_BLANK),
                Arguments.of("건강보험은 있지만 종류가 빈칸", BLANK_TYPE, NOT_FOUND,
                        "200 건강보험 종류 모름 의료급여 없음 기초생활수급 없음", HEALTH_TYPE_BLANK),
                Arguments.of("건강보험은 있지만 처음 보는 종류", UNFAMILIAR_TYPE, NOT_FOUND,
                        "200 건강보험 특례 의료급여 없음 기초생활수급 없음", HEALTH_TYPE_UNSUPPORTED),
                Arguments.of("건강보험은 있지만 종류가 글자가 아닌 숫자", new Reply(200, "{\"eligible\":true,\"type\":1}"), NOT_FOUND,
                        LOOKUP_FAILED, NOT_CALCULATED),
                Arguments.of("의료급여는 있지만 종류가 응답에 없고 건강보험은 일반", GENERAL, WITHOUT_TYPE,
                        "200 건강보험 일반 의료급여 종류 모름 기초생활수급 없음", ASSISTANCE_TYPE_BLANK),
                Arguments.of("의료급여는 있지만 처음 보는 종류이고 건강보험은 일반", GENERAL, UNFAMILIAR_TYPE,
                        "200 건강보험 일반 의료급여 특례 기초생활수급 없음", ASSISTANCE_TYPE_UNSUPPORTED));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unknownTypes")
    @DisplayName("자격은 있지만 종류를 알 수 없으면 금액을 계산하지 않고 막힌 까닭과 확인할 항목을 알리며 조회 자체가 실패할 때만 잠시 뒤 다시 하라고 하고 종류가 확인되면 정해진 금액을 한 번 받는다")
    void unknownTypeBlocksPaymentInsteadOfFullCharge(String answer, Reply health, Reply assistance, String shownType, String refusal) throws Exception {
        // given
        Long treatment = startedTreatment("바다온");
        assertThat(registerFee(treatment)).isEqualTo(201);
        Long patient = patientOf(treatment);
        String guide = refusal.equals(NOT_CALCULATED) ? "400 " + BLOCKED : refusal;
        DESK.answer(health, assistance, NOT_FOUND);

        // when
        List<String> shown = List.of(qualification(patient), amount(treatment, patient));
        boolean stored = isStored(patient);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitPayment(treatment);
        Ledger waiting = ledger(payment);
        List<String> blocked = List.of(answer(complete(payment, cashier)), answer(collectPart(payment)));
        DESK.fail();
        List<String> failed = List.of(answer(complete(payment, cashier)), answer(collectPart(payment)));
        DESK.answer(health, assistance, NOT_FOUND);
        String blockedAgain = answer(complete(payment, cashier));
        Ledger afterBlocked = ledger(payment);
        DESK.recover();
        List<String> known = List.of(qualification(patient), amount(treatment, patient));
        HttpResponse<String> recalculated = complete(payment, cashier);
        HttpResponse<String> paid = complete(payment, cashier, checkAmount(payment));

        // then
        assertThat(shown).containsExactly(shownType, refusal);
        assertThat(stored).isFalse();
        assertThat(waiting).isEqualTo(UNDECIDED);
        assertThat(blocked).containsExactly(guide, guide);
        assertThat(failed).containsExactly("400 " + BLOCKED, "400 " + BLOCKED);
        assertThat(blockedAgain).isEqualTo(guide);
        assertThat(afterBlocked).isEqualTo(UNDECIDED);
        assertThat(known).containsExactly(GENERAL_ONLY, SHARED);
        assertAnswer(recalculated, 409, CHECK_AGAIN);
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
    }

    static Stream<Arguments> knownTypes() {
        return Stream.of(
                Arguments.of("건강보험 일반", GENERAL, NOT_FOUND, NOT_FOUND, 10_000L, true),
                Arguments.of("건강보험 의원", typed("의원"), NOT_FOUND, NOT_FOUND, 15_000L, true),
                Arguments.of("건강보험 약국", typed("약국"), NOT_FOUND, NOT_FOUND, 25_000L, true),
                Arguments.of("의료급여 1종", NOT_FOUND, typed("1종"), NOT_FOUND, 0L, true),
                Arguments.of("의료급여 2종", NOT_FOUND, typed("2종"), NOT_FOUND, 2_500L, true),
                Arguments.of("종류 없이도 금액이 정해지는 기초생활수급", NOT_FOUND, NOT_FOUND, WITHOUT_TYPE, 0L, true),
                Arguments.of("의료급여 1종으로 금액이 정해지고 건강보험 종류만 모름", UNFAMILIAR_TYPE, typed("1종"), NOT_FOUND, 0L, false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("knownTypes")
    @DisplayName("금액을 정하는 자격의 종류가 확인되면 지금 비율대로 계산하고 수납을 막지 않으며 종류를 모르는 자격이 섞인 답은 저장하지 않는다")
    void knownTypeKeepsCurrentRate(String answer, Reply health, Reply assistance, Reply livelihood, long selfPay, boolean stored) throws Exception {
        // given
        Long treatment = startedTreatment("사려니");
        assertThat(registerFee(treatment)).isEqualTo(201);
        Long patient = patientOf(treatment);
        DESK.answer(health, assistance, livelihood);

        // when
        String shown = amount(treatment, patient);
        boolean kept = isStored(patient);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Ledger decided = ledger(awaitPayment(treatment));

        // then
        assertThat(shown).isEqualTo("200 총액 50000 본인부담 " + selfPay + " 보험 " + (50_000 - selfPay));
        assertThat(decided).isEqualTo(new Ledger("UNPAID", 50_000L, selfPay, 50_000 - selfPay, selfPay, 0L, null, List.of()));
        assertThat(kept).isEqualTo(stored);
    }

    @Test
    @DisplayName("예전 이름으로 저장된 자격 없음이 남아 있어도 읽지 않고 새로 조회한 자격과 금액을 쓰며 예전 값은 지우거나 바꾸지 않는다")
    void absenceStoredUnderOldNameIsIgnoredAndKept() throws Exception {
        // given
        Long treatment = startedTreatment("아라찬");
        assertThat(registerFee(treatment)).isEqualTo(201);
        Long patient = patientOf(treatment);
        String oldName = "qualification:patient:" + HOME + ":" + patient;
        String oldValue = OLD_ABSENCE.formatted(patient);
        redis.opsForValue().set(oldName, oldValue, Duration.ofDays(1));

        // when
        List<String> refused = List.of(qualification(patient), amount(treatment, patient));
        DESK.recover();
        List<String> fresh = List.of(qualification(patient), amount(treatment, patient));
        int asked = DESK.calls();
        List<String> again = List.of(qualification(patient), amount(treatment, patient));
        int askedAgain = DESK.calls() - asked;

        // then
        assertThat(refused).containsExactly(LOOKUP_FAILED, NOT_CALCULATED);
        assertThat(fresh).containsExactly(GENERAL_ONLY, SHARED);
        assertThat(again).isEqualTo(fresh);
        assertThat(askedAgain).isZero();
        assertThat(redis.hasKey("qualification:confirmed:" + HOME + ":" + patient)).isTrue();
        assertThat(redis.opsForValue().get(oldName)).isEqualTo(oldValue);
        assertThat(redis.getExpire(oldName)).isBetween(86_000L, 86_400L);
    }

    @Test
    @DisplayName("확인한 금액이 없거나 하나라도 다르면 완료도 일부 수납도 기록을 남기지 않고 지금 금액을 알려 주며 권한이 없거나 다른 병원 직원에게는 금액을 알려 주지 않는다")
    void unconfirmedAmountIsRefusedWithLatestAmount() throws Exception {
        // given
        Long payment = decidedPayment("한가을");
        List<String> amounts = List.of("", ",\"confirmedSelfPay\":10000", ",\"confirmedRemainMoney\":10000",
                ",\"confirmedSelfPay\":null,\"confirmedRemainMoney\":null",
                ",\"confirmedSelfPay\":9999,\"confirmedRemainMoney\":10000", ",\"confirmedSelfPay\":10000,\"confirmedRemainMoney\":9999");

        // when
        List<HttpResponse<String>> refused = new ArrayList<>();
        for (String amount : amounts) {
            refused.add(send(collection(COMPLETE, payment, cashier, amount)));
            refused.add(send(collection(PART, payment, cashier, amount)));
        }
        Ledger afterRefused = ledger(payment);
        List<HttpResponse<String>> outsiders = List.of(complete(payment, token("pay-reception")), complete(payment, token("pay-other-cashier")));
        HttpResponse<String> paid = complete(payment, cashier, latestAmount(refused.get(0)));

        // then
        assertThat(afterRefused).isEqualTo(KNOWN);
        assertThat(refused).extracting(this::answer).containsExactlyElementsOf(Stream.of(NOT_SHOWN, NOT_SHOWN, NOT_SHOWN, NOT_SHOWN, CHANGED, CHANGED)
                .flatMap(reason -> Stream.of(reason, reason)).map(reason -> "409 " + notice(reason, "10,000원", "10,000원")).toList());
        for (HttpResponse<String> response : refused) {
            JsonNode body = json.readTree(response.body());
            assertThat(body.path("errorCode").asText()).isEqualTo("PAYMENT_AMOUNT_CHECK_REQUIRED");
            assertThat(body.path("details").toString()).isEqualTo("{\"paymentStatus\":\"UNPAID\",\"paymentTotalAmount\":50000,"
                    + "\"paymentSelfPay\":10000,\"paymentCurrentMoney\":0,\"paymentRemainMoney\":10000}");
        }
        assertThat(outsiders).extracting(HttpResponse::statusCode).containsExactly(403, 404);
        assertThat(outsiders).extracting(HttpResponse::body).noneMatch(body -> body.contains("10000") || body.contains("10,000"));
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(KNOWN_PAID);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {COMPLETE, PART})
    @DisplayName("재확인 안내가 직원 화면에 닿지 않아 옛 요청을 그대로 다시 보내도 돈을 받지 않고 다시 안내하며 새 금액을 확인한 요청에서 한 번만 완납된다")
    void resentRequestAfterLostNoticeNeverCollects(String kind) throws Exception {
        // given
        Long payment = undecidedPayment("하온유");
        DESK.recover();
        loseAnswer(kind, payment, "");
        await("안내를 받지 못한 요청이 처리되지 않았다", "SELECT payment_id FROM payment WHERE payment_id = ? AND payment_self_pay = 10000", payment);
        Thread.sleep(1_200);

        // when
        HttpResponse<String> resent = send(collection(kind, payment, cashier, ""));
        Ledger afterResent = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, latestAmount(resent));

        // then
        assertThat(afterResent).isEqualTo(RECALCULATED);
        assertAnswer(resent, 409, notice(NOT_SHOWN, "10,000원", "10,000원"));
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
    }

    @Test
    @DisplayName("일부 수납이 끝났다는 답이 직원 화면에 닿지 않아 같은 요청을 다시 보내도 두 번 받지 않고 이미 줄어든 금액을 알려 준다")
    void resentPartialPaymentAfterLostAnswerIsNotCollectedTwice() throws Exception {
        // given
        Long payment = decidedPayment("유하람");
        String shown = confirmed(checkAmount(payment));
        loseAnswer(PART, payment, shown);
        await("답을 받지 못한 일부 수납이 기록되지 않았다", "SELECT payment_id FROM payment WHERE payment_id = ? AND payment_current_money = 3000", payment);

        // when
        HttpResponse<String> resent = send(collection(PART, payment, cashier, shown));

        // then
        assertThat(ledger(payment)).isEqualTo(KNOWN_PART);
        assertAnswer(resent, 409, notice(CHANGED, "10,000원", "7,000원"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {COMPLETE, PART})
    @DisplayName("다른 직원이 먼저 일부 수납하면 옛 금액을 보던 직원의 요청은 돈을 받지 않고 남은 금액을 다시 확인한 뒤에 나머지만 받는다")
    void amountCollectedByAnotherStaffMustBeCheckedAgain(String kind) throws Exception {
        // given
        Long payment = decidedPayment("송이든");
        JsonNode shown = checkAmount(payment);
        HttpResponse<String> another = collectPart(payment, shown);

        // when
        HttpResponse<String> outdated = send(collection(kind, payment, cashier, confirmed(shown)));
        Ledger afterOutdated = ledger(payment);
        HttpResponse<String> paid = complete(payment, cashier, latestAmount(outdated));

        // then
        assertAnswer(another, 200, PART_DONE);
        assertThat(afterOutdated).isEqualTo(KNOWN_PART);
        assertAnswer(outdated, 409, notice(CHANGED, "10,000원", "7,000원"));
        assertAnswer(paid, 200, COMPLETED);
        assertThat(ledger(payment)).isEqualTo(
                new Ledger("PAID", 50_000L, 10_000L, 40_000L, 0L, 10_000L, null, List.of("COLLECT:3000:CASH", "COLLECT:7000:CASH")));
    }

    @Test
    @DisplayName("조회가 돌아온 직후 금액을 확인하지 않은 완료 요청 서른 개가 겹치면 한 건도 받지 않고 금액을 확인한 완료 요청 서른 개가 겹치면 한 건만 받는다")
    void thirtyCompletionsCollectOnlyAfterAmountIsConfirmed() throws Exception {
        // given
        Long payment = undecidedPayment("도하늘");
        DESK.recover();

        // when
        List<String> unconfirmed = answers(sendTogether(30, completion(payment, cashier, null)));
        Ledger afterUnconfirmed = ledger(payment);
        List<String> confirmed = answers(sendTogether(30, completion(payment, cashier, checkAmount(payment))));

        // then
        assertThat(afterUnconfirmed).isEqualTo(RECALCULATED);
        assertThat(unconfirmed).hasSize(30).isSubsetOf("409 " + CHECK_AGAIN, "409 " + notice(NOT_SHOWN, "10,000원", "10,000원"));
        assertThat(ledger(payment)).isEqualTo(PAID_ONCE);
        assertThat(confirmed).hasSize(30).isSubsetOf("200 " + COMPLETED, "200 " + ALREADY).containsOnlyOnce("200 " + COMPLETED);
    }

    @Test
    @DisplayName("같은 금액을 확인한 일부 수납 요청 서른 개가 겹치면 한 건만 받고 나머지는 줄어든 금액을 안내받는다")
    void thirtySamePartialPaymentsCollectOnce() throws Exception {
        // given
        Long payment = decidedPayment("백마루");
        HttpRequest part = collection(PART, payment, cashier, confirmed(checkAmount(payment)));

        // when
        List<String> together = answers(sendTogether(30, part));

        // then
        assertThat(ledger(payment)).isEqualTo(KNOWN_PART);
        assertThat(together).hasSize(30).isSubsetOf("200 " + PART_DONE, "409 " + notice(CHANGED, "10,000원", "7,000원")).containsOnlyOnce("200 " + PART_DONE);
    }

    @Test
    @DisplayName("같은 금액을 확인한 완료와 일부 수납 요청이 서른 개 섞여 겹쳐도 먼저 처리된 한 건만 돈을 받는다")
    void thirtyMixedRequestsCollectOnce() throws Exception {
        // given
        Long payment = decidedPayment("신여울");
        JsonNode shown = checkAmount(payment);
        HttpRequest completion = completion(payment, cashier, shown);
        HttpRequest part = collection(PART, payment, token("pay-admin"), confirmed(shown));

        // when
        List<CompletableFuture<HttpResponse<String>>> sent = new ArrayList<>();
        for (int pair = 0; pair < 15; pair++) {
            sent.addAll(sendTogether(1, completion));
            sent.addAll(sendTogether(1, part));
        }
        List<String> together = answers(sent);

        // then
        assertThat(ledger(payment)).isIn(KNOWN_PAID, KNOWN_PART);
        assertThat(together).hasSize(30).isSubsetOf("200 " + COMPLETED, "200 " + ALREADY, "200 " + PART_DONE,
                "400 완납된 결제는 수정할 수 없습니다.", "409 " + notice(CHANGED, "10,000원", "7,000원"));
        assertThat(together).filteredOn(answer -> answer.equals("200 " + COMPLETED) || answer.equals("200 " + PART_DONE)).hasSize(1);
    }

    @ParameterizedTest(name = "이번에 받을 금액 {0}원")
    @ValueSource(longs = {0, 10_000, 10_001})
    @DisplayName("이번에 받을 금액이 0원이거나 남은 금액보다 작지 않으면 오류 없이 까닭을 알리고 돈을 받지 않는다")
    void partialAmountOutsideRemainingIsRefused(long amount) throws Exception {
        // given
        Long payment = decidedPayment("황보람");
        String body = "{\"paymentAmount\":" + amount + ",\"paymentMethod\":\"CASH\"" + confirmed(checkAmount(payment)) + "}";

        // when
        HttpResponse<String> refused = send(request("/api/payment/" + payment, cashier).PUT(HttpRequest.BodyPublishers.ofString(body)).build());

        // then
        assertThat(ledger(payment)).isEqualTo(KNOWN);
        assertAnswer(refused, 400, "이번에 받을 금액은 0원보다 크고 남은 금액 10,000원보다 작아야 합니다. 남은 금액을 모두 받으려면 수납 완료로 처리해 주세요.");
    }

    @Test
    @DisplayName("금액이 정해지지 않은 수납은 미납이 아니라 금액 미확정으로 세고 정해지면 미수납과 일부 수납과 완납으로 한 건씩만 옮겨 가며 화면 건수와 목록과 일별과 기간별과 상태별 통계가 늘 같다")
    void undecidedPaymentIsCountedApartAndNeverTwice() throws Exception {
        // given
        Counts before = counts();
        Long payment = undecidedPayment("채다은");

        // when
        Counts undecided = counts();
        List<Boolean> listedWhileUndecided = List.of(isListed(payment, UNPAID_ONLY), isListed(payment, UNDECIDED_ONLY));
        DESK.recover();
        complete(payment, cashier);
        Counts decided = counts();
        List<Boolean> listedAfterDecided = List.of(isListed(payment, UNPAID_ONLY), isListed(payment, UNDECIDED_ONLY));
        collectPart(payment, checkAmount(payment));
        Counts partial = counts();
        complete(payment, cashier, checkAmount(payment));
        Counts paid = counts();

        // then
        assertThat(undecided).isEqualTo(before.plus(0, 0, 1, 0));
        assertThat(decided).isEqualTo(before.plus(1, 0, 0, 0));
        assertThat(partial).isEqualTo(before.plus(0, 1, 0, 0));
        assertThat(paid).isEqualTo(before.plus(0, 0, 0, 1));
        assertThat(listedWhileUndecided).containsExactly(false, true);
        assertThat(listedAfterDecided).containsExactly(true, false);
    }

    @Test
    @DisplayName("상태와 빈 금액이 어떻게 섞여도 금액 미확정을 가르는 기준이 화면 건수와 목록과 일별과 기간별과 상태별 통계에서 같다")
    void everyMixOfStatusAndEmptyAmountIsCountedTheSame() throws Exception {
        // given
        List<Mix> mixes = List.of(
                new Mix("UNPAID", null, null, 0, 0, 1, 0),
                new Mix("UNPAID", 10_000L, null, 0, 0, 1, 0),
                new Mix("UNPAID", null, 0L, 0, 0, 1, 0),
                new Mix("PARTIAL", null, null, 0, 0, 1, 0),
                new Mix("PARTIAL", 10_000L, null, 0, 0, 1, 0),
                new Mix("UNPAID", 0L, 0L, 1, 0, 0, 0),
                new Mix("PARTIAL", 10_000L, 7_000L, 0, 1, 0, 0),
                new Mix("PAID", null, null, 0, 0, 0, 1),
                new Mix("REFUNDED", null, null, 0, 0, 0, 0),
                new Mix("CANCELLED", null, null, 0, 0, 0, 0));
        Long payment = undecidedPayment("구본아");
        change(payment, "CANCELLED", null, null);
        Counts before = counts();

        // when
        List<Counts> found = new ArrayList<>();
        List<Boolean> listedAsPartial = new ArrayList<>();
        for (Mix mix : mixes) {
            change(payment, mix.status(), mix.selfPay(), mix.remain());
            found.add(counts());
            listedAsPartial.add(isListed(payment, "status=PARTIAL&amountUndecided=true"));
        }

        // then
        assertThat(found).isEqualTo(mixes.stream().map(mix -> before.plus(mix.unpaid(), mix.partial(), mix.undecided(), mix.paid())).toList());
        assertThat(listedAsPartial).containsExactly(false, false, false, true, true, false, false, false, false, false);
    }

    @Test
    @DisplayName("금액 미확정 건수와 목록은 다른 병원 직원과 수납 조회 권한이 없는 의사에게 주지 않고 수납을 취소하면 금액 미확정에서 빠져 취소로만 남는다")
    void countsStayInsideHospitalAndPermission() throws Exception {
        // given
        Counts before = counts();
        Long payment = undecidedPayment("표은솔");
        String other = token("pay-other-cashier");

        // when
        JsonNode otherCounts = json.readTree(get("/api/payment/counts", other).body());
        JsonNode otherList = json.readTree(get("/api/payment?amountUndecided=true", other).body());
        List<Integer> byDoctor = List.of(get("/api/payment/counts", doctor).statusCode(), get("/api/payment?amountUndecided=true", doctor).statusCode());
        boolean listed = isListed(payment, UNDECIDED_ONLY);
        HttpResponse<String> cancelled = post("/api/payment/" + payment + "/cancel", token("pay-admin"), "{\"cancelReason\":\"진료 정정\"}");
        List<Boolean> listedAfterCancel = List.of(isListed(payment, UNDECIDED_ONLY), isListed(payment, "status=CANCELLED&amountUndecided=true"));

        // then
        assertThat(otherCounts.toString()).isEqualTo("{\"unpaidCount\":0,\"partialCount\":0,\"amountUndecidedCount\":0}");
        assertThat(otherList.path("totalElements").asLong(-1)).isZero();
        assertThat(byDoctor).containsExactly(403, 403);
        assertThat(listed).isTrue();
        assertAnswer(cancelled, 200, "결제를 취소했습니다.");
        assertThat(listedAfterCancel).containsExactly(false, true);
        assertThat(counts()).isEqualTo(before);
    }

    private Counts counts() throws Exception {
        StatisticsLoad.collect(dataSource, CLICKHOUSE);
        LocalDate today = LocalDate.now();
        String range = "?startDate=" + today.minusDays(1) + "&endDate=" + today;
        JsonNode screen = json.readTree(get("/api/payment/counts", cashier).body());
        JsonNode daily = data("/api/payment/statistics/daily");
        JsonNode period = data("/api/payment/statistics/period" + range);
        JsonNode unpaid = data("/api/payment/statistics/unpaid");
        JsonNode summary = data("/api/payment/analytics/summary" + range);
        Map<String, JsonNode> byStatus = new HashMap<>();
        data("/api/payment/analytics/status" + range).forEach(row -> byStatus.put(row.path("paymentStatus").asText(), row));

        Counts listed = new Counts(total(UNPAID_ONLY), total("status=PARTIAL&amountUndecided=false"), total(UNDECIDED_ONLY), total("status=PAID"));
        assertThat(List.of(screen.path("unpaidCount").asLong(-1), screen.path("partialCount").asLong(-1), screen.path("amountUndecidedCount").asLong(-1)))
                .as("화면 건수").containsExactly(listed.unpaid(), listed.partial(), listed.undecided());
        assertThat(statistics(daily)).as("일별 통계").isEqualTo(listed);
        assertThat(statistics(period)).as("기간별 통계").isEqualTo(listed);
        assertThat(List.of(unpaid.path("count").asLong(-1), unpaid.path("amountUndecidedCount").asLong(-1)))
                .as("미납 통계").containsExactly(listed.unpaid() + listed.partial(), listed.undecided());
        assertThat(new Counts(rows(byStatus, "UNPAID"), rows(byStatus, "PARTIAL"), rows(byStatus, "AMOUNT_UNDECIDED"), rows(byStatus, "PAID")))
                .as("상태별 분석").isEqualTo(listed);
        for (String field : List.of("paymentCount", "totalAmount", "unpaidAmount")) {
            assertThat(byStatus.values().stream().mapToLong(row -> row.path(field).asLong()).sum()).as("분석 합계 " + field)
                    .isEqualTo(summary.path(field).asLong(-1));
        }
        assertThat(byStatus.getOrDefault("AMOUNT_UNDECIDED", MissingNode.getInstance()).path("unpaidAmount").asLong()).isZero();
        return listed;
    }

    private static Counts statistics(JsonNode data) {
        JsonNode states = data.path("statusStatistics");
        long undecided = data.path("amountUndecidedCount").asLong(-1);
        long sum = undecided;
        for (JsonNode count : states) {
            sum += count.asLong();
        }
        assertThat(sum).as("상태별 건수와 금액 미확정의 합").isEqualTo(data.path("count").asLong(-1));
        return new Counts(states.path("UNPAID").asLong(), states.path("PARTIAL").asLong(), undecided, states.path("PAID").asLong());
    }

    private static long rows(Map<String, JsonNode> byStatus, String status) {
        return byStatus.getOrDefault(status, MissingNode.getInstance()).path("paymentCount").asLong();
    }

    private JsonNode data(String path) throws Exception {
        HttpResponse<String> response = get(path, cashier);
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        return json.readTree(response.body()).path("data");
    }

    private JsonNode list(String condition) throws Exception {
        return json.readTree(get("/api/payment?size=500&sort=paymentId,desc&" + condition, cashier).body());
    }

    private long total(String condition) throws Exception {
        return list(condition).path("totalElements").asLong(-1);
    }

    private boolean isListed(Long payment, String condition) throws Exception {
        for (JsonNode row : list(condition).path("content")) {
            if (row.path("paymentId").asLong() == payment) {
                return true;
            }
        }
        return false;
    }

    private static String typeGuide(String qualification, String problem, String supported) {
        return "400 " + qualification + " 자격은 있지만 " + problem + " 본인부담금을 계산할 수 없고 수납도 할 수 없습니다. 다시 시도해도 풀리지 않습니다. 공단 자격 조회에서 이 환자의 "
                + qualification + " 종류를 확인한 뒤 환자번호와 함께 시스템 관리자에게 알려 주세요. 종류가 바로잡히면 다시 수납할 수 있습니다. 계산할 수 있는 종류는 " + supported + "입니다.";
    }

    private static String notice(String reason, String selfPay, String remain) {
        return reason + " 본인부담은 " + selfPay + "이고 받을 금액은 " + remain + "입니다. 금액을 확인한 뒤 다시 수납해 주세요.";
    }

    private static String confirmed(JsonNode shown) {
        return ",\"confirmedSelfPay\":" + shown.path("paymentSelfPay") + ",\"confirmedRemainMoney\":" + shown.path("paymentRemainMoney");
    }

    private static Reply typed(String type) {
        return new Reply(200, "{\"eligible\":true,\"type\":\"" + type + "\"}");
    }

    private static void staff(JdbcTemplate setup, String loginId, String role, String institution) {
        setup.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd) VALUES (?, ?, 'unusable', ?, 'ACTIVE', ?)",
                loginId, loginId, role, institution);
        setup.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT u.id, i.institution_id, true FROM `user` u JOIN institution i ON i.institution_code = u.intt_cd WHERE u.login_id = ?", loginId);
    }

    private String token(String loginId) {
        return jdbc.queryForObject("SELECT id, role, intt_cd FROM `user` WHERE login_id = ?",
                (row, index) -> jwtUtil.generateAccessToken(row.getLong(1), row.getString(2), row.getString(3)).getValue(), loginId);
    }

    private Long startedTreatment(String patientName) throws Exception {
        int index = PATIENTS.incrementAndGet();
        HttpResponse<String> registered = post("/api/patient/register", cashier, "{\"patientName\":\"" + patientName
                + "\",\"patientRrn\":\"001300-" + (9_000_010 + index) + "\",\"patientGender\":\"F\",\"patientBirth\":\"1988-02-02\","
                + "\"patientEmail\":\"patient" + index + "@example.com\",\"patientTel\":\"010-0000-" + (1_010 + index) + "\",\"patientForeign\":\"N\"}");
        assertThat(registered.statusCode()).isEqualTo(201);
        return visit(json.readTree(registered.body()).path("patientNo").asLong());
    }

    private Long visit(Long patient) {
        jdbc.update("INSERT INTO check_in (patient_no, user_id, check_in_date, check_in_status, intt_cd) "
                + "SELECT ?, id, NOW(6), 'COMPLETED', ? FROM `user` WHERE login_id = 'pay-doctor'", patient, HOME);
        jdbc.update("INSERT INTO treatments (check_in_id, patient_no, treatment_doc, treatment_type, treatment_status, treatment_date, "
                + "treatment_start_time, intt_cd) SELECT check_in_id, patient_no, user_id, 'OUTPATIENT', 'IN_PROGRESS', NOW(6), NOW(6), intt_cd "
                + "FROM check_in WHERE patient_no = ? ORDER BY check_in_id DESC LIMIT 1", patient);
        return jdbc.queryForObject("SELECT MAX(treatment_id) FROM treatments WHERE patient_no = ?", Long.class, patient);
    }

    private Long patientOf(Long treatment) {
        return jdbc.queryForObject("SELECT patient_no FROM treatments WHERE treatment_id = ?", Long.class, treatment);
    }

    private Long treatmentOf(Long payment) {
        return jdbc.queryForObject("SELECT treatment_id FROM payment WHERE payment_id = ?", Long.class, payment);
    }

    private void change(Long payment, String status, Long selfPay, Long remain) {
        assertThat(jdbc.update("UPDATE payment SET payment_status = ?, payment_self_pay = ?, payment_remain_money = ? WHERE payment_id = ?",
                status, selfPay, remain, payment)).isEqualTo(1);
    }

    private Long undecidedPayment(String patientName) throws Exception {
        Long treatment = startedTreatment(patientName);
        assertThat(registerFee(treatment)).isEqualTo(201);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        return awaitBlockedPayment(treatment, 1);
    }

    private Long decidedPayment(String patientName) throws Exception {
        DESK.recover();
        Long treatment = startedTreatment(patientName);
        assertThat(registerFee(treatment)).isEqualTo(201);
        assertThat(finishTreatment(treatment)).isEqualTo(200);
        Long payment = awaitPayment(treatment);
        assertThat(ledger(payment)).isEqualTo(KNOWN);
        return payment;
    }

    private JsonNode checkAmount(Long payment) throws Exception {
        return json.readTree(get("/api/payment/" + payment, cashier).body()).path("data");
    }

    private JsonNode latestAmount(HttpResponse<String> notice) throws IOException {
        return json.readTree(notice.body()).path("details");
    }

    private int finishTreatment(Long treatment) throws Exception {
        return post("/api/treatment/" + treatment + "/complete", doctor, "{\"comment\":\"완료\",\"revisionNo\":0}").statusCode();
    }

    private int registerFee(Long treatment) throws Exception {
        return registerFee(treatment, "OUT-01");
    }

    private int registerFee(Long treatment, String code) throws Exception {
        Long type = jdbc.queryForObject("SELECT medical_type_id FROM medical_type WHERE medical_type_code = ?", Long.class, code);
        return post("/api/medicalfee/register?treatmentId=" + treatment, cashier, "{\"medicalTypeId\":" + type + ",\"quantity\":1}").statusCode();
    }

    private Long awaitBlockedPayment(Long treatment, int failures) throws InterruptedException {
        return await("자격 확인을 기다리는 수납이 생기지 않았다. 확인 실패 횟수 기준 " + failures,
                "SELECT payment_id FROM payment_recalculation_issue WHERE treatment_id = ? "
                        + "AND status = 'PENDING' AND reason = 'QUALIFICATION_FAILED' AND failure_count >= ?", treatment, failures);
    }

    private Long awaitPayment(Long treatment) throws InterruptedException {
        return await("진료의 수납이 생기지 않았다", "SELECT payment_id FROM payment WHERE treatment_id = ?", treatment);
    }

    private Long await(String missing, String sql, Object... values) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < end) {
            List<Long> found = jdbc.queryForList(sql, Long.class, values);
            if (!found.isEmpty()) {
                return found.get(0);
            }
            Thread.sleep(100);
        }
        throw new AssertionError("30초 안에 " + missing);
    }

    private Ledger ledger(Long payment) {
        List<String> receipts = jdbc.queryForList("SELECT CONCAT_WS(':', transaction_type, amount, payment_method) "
                + "FROM payment_transaction WHERE payment_id = ? ORDER BY transaction_id", String.class, payment);
        return jdbc.queryForObject("SELECT p.payment_status, p.payment_total_amount, p.payment_self_pay, p.payment_insurance_money, "
                + "p.payment_remain_money, p.payment_current_money, i.status FROM payment p "
                + "LEFT JOIN payment_recalculation_issue i ON i.payment_id = p.payment_id WHERE p.payment_id = ?",
                (row, index) -> new Ledger(row.getString(1), row.getObject(2, Long.class), row.getObject(3, Long.class), row.getObject(4, Long.class),
                        row.getObject(5, Long.class), row.getObject(6, Long.class), row.getString(7), receipts), payment);
    }

    private boolean isStored(Long patient) {
        return !redis.keys("qualification:*:" + HOME + ":" + patient).isEmpty();
    }

    private static String qualificationPath(Long patient) {
        return "/api/qualification/patient/" + patient;
    }

    private static String amountPath(Long treatment, Long patient) {
        return "/api/payment/calculate?treatmentId=" + treatment + "&patientNo=" + patient;
    }

    private String qualification(Long patient) throws Exception {
        return qualification(get(qualificationPath(patient), cashier));
    }

    private String qualification(HttpResponse<String> response) throws IOException {
        JsonNode body = json.readTree(response.body());
        JsonNode data = body.path("data");
        return response.statusCode() + " " + (response.statusCode() == 200
                ? "건강보험 " + kind(data.path("healthInsurance")) + " 의료급여 " + kind(data.path("medicalAssistance"))
                        + " 기초생활수급 " + kind(data.path("basicLivelihood"))
                : body.path("error").asText());
    }

    private String healthInsurance(Long patient) throws Exception {
        HttpResponse<String> response = get(qualificationPath(patient) + "/health-insurance", cashier);
        JsonNode body = json.readTree(response.body());
        return response.statusCode() + " " + (response.statusCode() == 200 ? "건강보험 " + kind(body.path("data")) : body.path("error").asText());
    }

    private static String kind(JsonNode part) {
        if (!part.path("eligible").isBoolean()) {
            return "모름";
        }
        if (!part.path("eligible").asBoolean()) {
            return "없음";
        }
        String type = part.path("type").asText("");
        return type.isBlank() ? "종류 모름" : type;
    }

    private String amount(Long treatment, Long patient) throws Exception {
        return amount(get(amountPath(treatment, patient), cashier));
    }

    private String amount(HttpResponse<String> response) throws IOException {
        JsonNode body = json.readTree(response.body());
        JsonNode data = body.path("data");
        return response.statusCode() + " " + (response.statusCode() == 200
                ? "총액 " + data.path("totalAmount").asText() + " 본인부담 " + data.path("selfPay").asText() + " 보험 " + data.path("insuranceMoney").asText()
                : body.path("message").asText());
    }

    private void assertAnswer(HttpResponse<String> response, int status, String message) {
        assertThat(message(response)).isEqualTo(message);
        assertThat(response.statusCode()).isEqualTo(status);
    }

    private String answer(HttpResponse<String> response) {
        return response.statusCode() + " " + message(response);
    }

    private String message(HttpResponse<String> response) {
        try {
            return json.readTree(response.body()).path("message").asText();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> complete(Long payment, String token) throws Exception {
        return complete(payment, token, null);
    }

    private HttpResponse<String> complete(Long payment, String token, JsonNode shown) throws Exception {
        return send(completion(payment, token, shown));
    }

    private CompletableFuture<HttpResponse<String>> completeLater(Long payment) {
        return client.sendAsync(completion(payment, cashier, null), HttpResponse.BodyHandlers.ofString());
    }

    private List<CompletableFuture<HttpResponse<String>>> sendTogether(int count, HttpRequest request) {
        return Stream.generate(() -> client.sendAsync(request, HttpResponse.BodyHandlers.ofString())).limit(count).toList();
    }

    private List<String> answers(List<CompletableFuture<HttpResponse<String>>> sent) {
        return sent.stream().map(CompletableFuture::join).map(this::answer).toList();
    }

    private void loseAnswer(String kind, Long payment, String amounts) throws IOException {
        String body = body(kind, amounts);
        try (Socket socket = startRequest(kind.equals(COMPLETE) ? "POST /api/payment/" + payment + "/complete" : "PUT /api/payment/" + payment, cashier, body)) {
            socket.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private Socket startRequest(String target, String token, String body) throws IOException {
        Socket socket = new Socket("127.0.0.1", serverPort);
        socket.setSoTimeout(20_000);
        socket.getOutputStream().write((target + " HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer " + token
                + "\r\nContent-Type: application/json\r\nContent-Length: " + body.length() + "\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        return socket;
    }

    private String finishRequest(Socket socket, String body) throws IOException {
        try (socket) {
            socket.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String body(String kind, String amounts) {
        return (kind.equals(COMPLETE) ? "{\"paymentMethod\":\"CASH\"" : "{\"paymentAmount\":3000,\"paymentMethod\":\"CASH\"") + amounts + "}";
    }

    private HttpRequest collection(String kind, Long payment, String token, String amounts) {
        HttpRequest.BodyPublisher body = HttpRequest.BodyPublishers.ofString(body(kind, amounts));
        return kind.equals(COMPLETE) ? request("/api/payment/" + payment + "/complete", token).POST(body).build()
                : request("/api/payment/" + payment, token).PUT(body).build();
    }

    private HttpRequest completion(Long payment, String token, JsonNode shown) {
        return collection(COMPLETE, payment, token, shown == null ? "" : confirmed(shown));
    }

    private HttpResponse<String> collectPart(Long payment) throws Exception {
        return send(collection(PART, payment, token("pay-admin"), ""));
    }

    private HttpResponse<String> collectPart(Long payment, JsonNode shown) throws Exception {
        return send(collection(PART, payment, token("pay-admin"), confirmed(shown)));
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return client.send(request(path, token).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String token, String body) throws Exception {
        return client.send(request(path, token).POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path, String token) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json");
    }

    private static final class QualificationDesk {
        private final AtomicInteger calls = new AtomicInteger();
        private final Queue<HttpExchange> held = new ConcurrentLinkedQueue<>();
        private final int port;
        private volatile Map<String, Reply> replies = Map.of();
        private volatile boolean holding;
        private HttpServer server;

        QualificationDesk() {
            try (ServerSocket reserved = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                port = reserved.getLocalPort();
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }

        String baseUrl() {
            return "http://127.0.0.1:" + port;
        }

        int calls() {
            return calls.get();
        }

        void hold() {
            holding = true;
        }

        void letNewCallsThrough() {
            holding = false;
        }

        void awaitHeld(int count) throws InterruptedException {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (held.size() < count) {
                if (System.nanoTime() > end) {
                    throw new AssertionError("답을 미뤄 둔 조회가 " + count + "건이 되지 않았다. 지금 " + held.size() + "건");
                }
                Thread.sleep(10);
            }
        }

        void releaseHeld() throws IOException {
            holding = false;
            for (HttpExchange exchange = held.poll(); exchange != null; exchange = held.poll()) {
                send(exchange);
            }
        }

        void refuse() {
            holding = false;
            held.clear();
            if (server != null) {
                server.stop(0);
                server = null;
            }
        }

        void fail() {
            answer(BROKEN, BROKEN, BROKEN);
        }

        void recover() {
            answer(GENERAL, NOT_FOUND, NOT_FOUND);
        }

        void answer(Reply health, Reply assistance, Reply livelihood) {
            replies = Map.of("/health", health, "/medical-assistance", assistance, "/basic-livelihood", livelihood);
            if (server != null) {
                return;
            }
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
            server.createContext("/", this::reply);
            server.start();
        }

        private void reply(HttpExchange exchange) throws IOException {
            calls.incrementAndGet();
            exchange.getRequestBody().transferTo(OutputStream.nullOutputStream());
            if (holding) {
                held.add(exchange);
                return;
            }
            send(exchange);
        }

        private void send(HttpExchange exchange) throws IOException {
            Reply reply = replies.get(exchange.getRequestURI().getPath());
            if (reply == SILENT) {
                return;
            }
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            if (body.length > 0) {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
            }
            exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        }
    }
}
