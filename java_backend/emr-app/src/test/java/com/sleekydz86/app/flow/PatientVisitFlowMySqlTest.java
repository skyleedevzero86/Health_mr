package com.sleekydz86.app.flow;

import com.sleekydz86.app.testsupport.RejectionReasons;
import org.junit.jupiter.api.extension.ExtendWith;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.core.config.PrefixedStringRedisSerializer;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.core.testsupport.RedisTarget;
import com.sleekydz86.finance.qualification.standin.QualificationStandInServer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {EmrApplication.class, PatientVisitFlowMySqlTest.RedisWiring.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "app.scheduling.enabled=false",
                "spring.mail.host=127.0.0.1", "spring.mail.port=1"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledOnMySqlTarget
@ExtendWith(RejectionReasons.class)
class PatientVisitFlowMySqlTest {

    private static final String HOME = "T001";
    private static final String ADMIN = "flow-admin";
    private static final String RECEPTION = "flow-reception";
    private static final String DOCTOR = "flow-doctor";
    private static final String NURSE = "flow-nurse";
    private static final String PHARMACIST = "flow-pharmacist";

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("visit_flow")
            .withUsername("test")
            .withPassword("test");

    static final RedisTarget REDIS = RedisTarget.of("redis:7-alpine");
    private static final int DESK_PORT = freePort();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("qualification.mock-api-url", () -> "http://127.0.0.1:" + DESK_PORT);
        registry.add("qualification.stand-in.enabled", () -> "true");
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

    private record Visit(String checkIn, String treatment, String prescription, String examination, String payment) {
    }

    private record Money(Long fees, Long total, Long selfPay, Long insurance, Long received, Long remain, List<String> receipts) {
    }

    @Value("${local.server.port}")
    private int serverPort;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    @Autowired
    private QualificationStandInServer desk;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private JdbcTemplate jdbc;

    @BeforeAll
    static void createSchemaAndStaff() throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            for (Path file : MigrationSql.newDatabase()) {
                if (Files.readAllLines(file).stream().anyMatch(line -> !line.isBlank() && !line.startsWith("--"))) {
                    ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(file), StandardCharsets.UTF_8));
                }
            }
            JdbcTemplate setup = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            setup.update("INSERT INTO institution (institution_code, institution_name, is_active, intt_cd) VALUES (?, '한빛병원', true, ?)", HOME, HOME);
            setup.update("INSERT INTO department (department_code, department_name, department_type) VALUES ('INTERNAL', '내과', 'CLINICAL')");
            for (List<String> staff : List.of(List.of(ADMIN, "ADMIN"), List.of(RECEPTION, "STAFF"), List.of(DOCTOR, "DOCTOR"),
                    List.of(NURSE, "NURSE"), List.of(PHARMACIST, "PHARMACIST"))) {
                setup.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                        + "SELECT ?, ?, 'unusable', ?, 'ACTIVE', ?, id FROM department WHERE department_code = 'INTERNAL'",
                        staff.get(0), staff.get(0), staff.get(1), HOME);
            }
            setup.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                    + "SELECT u.id, i.institution_id, true FROM `user` u JOIN institution i ON i.institution_code = u.intt_cd");
            setup.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                    + "SELECT intt_cd, id, 'PAYMENT_COMPLETE', 1, id, NOW(6), '수납 담당' FROM `user` WHERE login_id = ?", RECEPTION);
        }
    }

    @BeforeEach
    void prepare() {
        desk.start();
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    @DisplayName("의사가 출근한 뒤 한 환자의 접수와 진료와 처방과 조제와 검사 결과와 진료비가 수납까지 이어지고 본인부담금과 거래 기록과 잔액이 맞는다")
    void oneVisitRunsFromAttendanceToPayment() throws Exception {
        // given
        Long consultation = medicalType("OUT-01", "외래 진찰", 30_000);
        Long blood = medicalType("LAB-01", "일반 혈액 검사", 10_000);
        post(RECEPTION, "/api/examination/register", 201, Map.of("examinationName", "일반 혈액", "examinationType", "혈액",
                "examinationLocation", "채혈실", "examinationPrice", "10000"));
        Long examination = jdbc.queryForObject("SELECT examination_id FROM examination WHERE examination_name = '일반 혈액'", Long.class);

        // when
        post(DOCTOR, "/api/attendance", 201, Map.of("attendanceType", "CHECK_IN",
                "attendanceTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))));
        Long patient = registerPatient("이가온", 1);
        JsonNode checkIn = post(RECEPTION, "/api/check-in/register", 201, Map.of("patientNo", patient, "departmentId", department()));
        Long treatment = startTreatment(checkIn.path("checkInId").asLong());
        Long prescription = post(DOCTOR, "/api/prescription/register", 201, Map.of("treatmentId", treatment, "patientNo", patient,
                "prescriptionDocId", idOf(DOCTOR), "prescriptionType", "OUTPATIENT", "prescriptionItems", List.of(Map.of(
                        "drugCode", "642100100", "drugName", "아세트아미노펜정", "dosage", "식후 30분", "dose", "1정",
                        "frequency", 3, "days", 3, "totalQuantity", 9, "unit", "정")))).path("prescriptionId").asLong();
        post(DOCTOR, "/api/prescription/" + prescription + "/prescribe", 200, Map.of());
        post(PHARMACIST, "/api/prescription/" + prescription + "/dispense", 200, Map.of());
        post(NURSE, "/api/examination/result/register", 201, Map.of("examinationId", examination, "patientNo", patient, "treatmentId", treatment,
                "examinationDate", LocalDate.now().toString(), "examinationResult", "백혈구 6.1", "examinationNormal", true));
        registerFee(treatment, consultation, 1);
        registerFee(treatment, blood, 2);
        Long payment = finishTreatment(treatment);
        Money before = money(treatment);
        JsonNode decided = get("/api/payment/calculate?treatmentId=" + treatment + "&patientNo=" + patient);
        JsonNode shown = get("/api/payment/" + payment);
        JsonNode paid = complete(payment, shown);

        // then
        assertThat(checkIn.path("userId").asLong()).isEqualTo(idOf(DOCTOR));
        assertThat(visit(treatment)).isEqualTo(new Visit("COMPLETED", "COMPLETED", "DISPENSED", "백혈구 6.1", "PAID"));
        assertThat(before).isEqualTo(new Money(50_000L, 50_000L, 10_000L, 40_000L, 0L, 10_000L, List.of()));
        assertThat(decided.path("totalAmount").asLong()).isEqualTo(50_000);
        assertThat(decided.path("selfPay").asLong()).isEqualTo(10_000);
        assertThat(shown.path("paymentSelfPay").asLong()).isEqualTo(10_000);
        assertThat(shown.path("paymentRemainMoney").asLong()).isEqualTo(10_000);
        assertThat(paid.path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(money(treatment)).isEqualTo(new Money(50_000L, 50_000L, 10_000L, 40_000L, 10_000L, 0L,
                List.of("COLLECT:10000:CASH:" + RECEPTION)));
    }

    @Test
    @DisplayName("진료비를 넣지 않은 진료는 0원으로 완납되지만 받은 돈의 거래 기록은 생기지 않는다")
    void visitWithoutFeeIsPaidAsZeroWithoutReceipt() throws Exception {
        // given
        Long patient = registerPatient("박누리", 2);
        Long treatment = startTreatment(post(RECEPTION, "/api/check-in/register", 201, Map.of("patientNo", patient,
                "departmentId", department(), "userId", idOf(DOCTOR))).path("checkInId").asLong());
        Long payment = finishTreatment(treatment);
        Money before = money(treatment);

        // when
        JsonNode paid = complete(payment, get("/api/payment/" + payment));

        // then
        assertThat(before).isEqualTo(new Money(null, 0L, 0L, 0L, 0L, 0L, List.of()));
        assertThat(paid.path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(visit(treatment)).isEqualTo(new Visit("COMPLETED", "COMPLETED", null, null, "PAID"));
        assertThat(money(treatment)).isEqualTo(before);
    }

    @Test
    @DisplayName("자격 조회가 끊긴 동안에는 조회와 수납이 실패로 답하고 다시 이으면 확인한 금액을 한 번만 받는다")
    void lookupOutageBlocksPaymentUntilItReturns() throws Exception {
        // given
        Long consultation = medicalType("OUT-02", "외래 재진", 50_000);
        Long patient = registerPatient("정하람", 3);
        Long treatment = startTreatment(post(RECEPTION, "/api/check-in/register", 201, Map.of("patientNo", patient,
                "departmentId", department(), "userId", idOf(DOCTOR))).path("checkInId").asLong());
        registerFee(treatment, consultation, 1);
        desk.stop();

        // when
        Long payment = finishTreatment(treatment);
        JsonNode failed = send(request(RECEPTION, "/api/qualification/patient/" + patient).GET().build(), 400);
        Money waiting = money(treatment);
        post(RECEPTION, "/api/payment/" + payment + "/complete", 400, Map.of("paymentMethod", "CASH"));
        Money refused = money(treatment);
        desk.start();
        JsonNode found = get("/api/qualification/patient/" + patient);
        post(RECEPTION, "/api/payment/" + payment + "/complete", 409, Map.of("paymentMethod", "CASH"));
        Money decided = money(treatment);
        JsonNode paid = complete(payment, get("/api/payment/" + payment));

        // then
        assertThat(failed.path("error").asText()).isEqualTo("자격 정보 조회 실패");
        assertThat(failed.has("data")).isFalse();
        assertThat(waiting.selfPay()).isNull();
        assertThat(waiting.receipts()).isEmpty();
        assertThat(refused).isEqualTo(waiting);
        assertThat(found.path("healthInsurance").path("eligible").asBoolean()).isTrue();
        assertThat(decided).isEqualTo(new Money(50_000L, 50_000L, 10_000L, 40_000L, 0L, 10_000L, List.of()));
        assertThat(paid.path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(money(treatment)).isEqualTo(new Money(50_000L, 50_000L, 10_000L, 40_000L, 10_000L, 0L,
                List.of("COLLECT:10000:CASH:" + RECEPTION)));
    }

    @Test
    @DisplayName("수납 업무 권한을 받은 간호사는 빠진 수납을 등록하고 나누어 받고 돌려주고 미수납을 취소하고 누락을 다시 만든다")
    void grantedNurseFinishesPaymentWork() throws Exception {
        // given
        for (String permission : List.of("PAYMENT_VIEW", "PAYMENT_REGISTER", "CASH_COLLECT", "PAYMENT_REFUND", "PAYMENT_CANCEL",
                "PAYMENT_RECOVERY_VIEW", "PAYMENT_RECOVERY_RETRY")) {
            jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                    + "SELECT intt_cd, id, ?, 1, id, NOW(6), '수납 지원' FROM `user` WHERE login_id = ?", permission, NURSE);
        }
        Long consultation = medicalType("OUT-03", "외래 상담", 50_000);
        Long patient = registerPatient("최다온", 4);
        Long treatment = startTreatment(post(RECEPTION, "/api/check-in/register", 201, Map.of("patientNo", patient,
                "departmentId", department(), "userId", idOf(DOCTOR))).path("checkInId").asLong());
        registerFee(treatment, consultation, 1);
        jdbc.update("DELETE FROM payment WHERE payment_id = ?", finishTreatment(treatment));

        // when
        long payment = send(request(NURSE, "/api/payment/register").header("X-Idempotency-Key", java.util.UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString("{\"treatmentId\":" + treatment + ",\"paymentMethod\":\"CASH\"}")).build(), 201)
                .path("data").path("paymentId").asLong();
        send(request(NURSE, "/api/payment/" + payment).PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                Map.of("paymentAmount", 4_000, "paymentMethod", "CASH", "confirmedSelfPay", 10_000, "confirmedRemainMoney", 10_000)))).build(), 200);
        send(request(NURSE, "/api/payment/" + payment + "/refund").header("X-Idempotency-Key", java.util.UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString("{\"refundAmount\":4000,\"refundMethod\":\"CASH\"}")).build(), 200);
        get("/api/payment/statistics/unpaid");
        List<String> receipts = money(treatment).receipts();
        Long second = startTreatment(post(RECEPTION, "/api/check-in/register", 201, Map.of("patientNo", registerPatient("한이든", 5),
                "departmentId", department(), "userId", idOf(DOCTOR))).path("checkInId").asLong());
        registerFee(second, consultation, 1);
        jdbc.update("DELETE FROM payment WHERE payment_id = ?", finishTreatment(second));
        send(request(NURSE, "/api/payment/" + payment).GET().build(), 200);
        JsonNode missing = send(request(NURSE, "/api/payment/recovery").GET().build(), 200).path("items");
        String retried = post(NURSE, "/api/payment/recovery/" + second + "/retry", 200, Map.of()).path("result").asText();
        Long created = jdbc.queryForObject("SELECT payment_id FROM payment WHERE treatment_id = ?", Long.class, second);
        post(NURSE, "/api/payment/" + created + "/cancel", 200, Map.of("cancelReason", "착오 등록"));

        // then
        assertThat(receipts).containsExactly("COLLECT:4000:CASH:" + NURSE, "REFUND:4000:CASH:" + NURSE);
        assertThat(missing).as("누락 목록에 보이는 진료").hasSize(1);
        assertThat(missing.get(0).path("treatmentId").asLong()).isEqualTo(second);
        assertThat(retried).isEqualTo("CREATED");
        assertThat(visit(second).payment()).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("급여 구분을 적지 않은 수가로 진료한 수납은 그대로 받지 않고 권한을 받은 원무가 구분을 확인한 뒤에 받는다")
    void visitWithoutCoverageKindIsConfirmedThenCollected() throws Exception {
        // given
        Long unspecified = post(ADMIN, "/api/medicaltype", 201, Map.of("medicalTypeCode", "OUT-04", "medicalTypeName", "예전 처치료", "medicalTypeFee", 50_000))
                .path("data").path("medicalTypeId").asLong();
        Long treatment = startTreatment(post(RECEPTION, "/api/check-in/register", 201, Map.of("patientNo", registerPatient("문가람", 0),
                "departmentId", department(), "userId", idOf(DOCTOR))).path("checkInId").asLong());
        registerFee(treatment, unspecified, 1);
        Long payment = finishTreatment(treatment);
        Long fee = jdbc.queryForObject("SELECT medical_fee_id FROM medical_fee WHERE treatment_id = ?", Long.class, treatment);
        Map<String, Object> choice = Map.of("reason", "처방 기록과 대조함", "items", List.of(Map.of("medicalFeeId", fee, "coverageKind", "COVERED")));
        Map<String, Object> collecting = Map.of("paymentMethod", "CASH", "confirmedSelfPay", 10_000, "confirmedRemainMoney", 10_000);

        // when
        JsonNode blocked = post(RECEPTION, "/api/payment/" + payment + "/complete", 400, collecting);
        confirmCoverage(RECEPTION, treatment, 403, choice);
        confirmCoverage(NURSE, treatment, 403, choice);
        Long covered = medicalType("OUT-05", "다시 정한 처치료", 50_000);
        send(request(RECEPTION, "/api/medicalfee/" + fee).PUT(HttpRequest.BodyPublishers.ofString(
                json.writeValueAsString(Map.of("medicalTypeId", covered, "reason", "항목 변경")))).build(), 403);
        jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                + "SELECT intt_cd, id, 'POLICY_MANAGE', 1, id, NOW(6), '급여 구분 담당' FROM `user` WHERE login_id = ?", RECEPTION);
        confirmCoverage(RECEPTION, treatment, 400, Map.of("reason", " ", "items", choice.get("items")));
        JsonNode confirmed = confirmCoverage(RECEPTION, treatment, 200, choice);
        post(RECEPTION, "/api/payment/" + payment + "/complete", 200, collecting);

        // then
        assertThat(blocked.toString()).contains("급여 구분");
        assertThat(confirmed.path("amountDecided").asBoolean()).isTrue();
        assertThat(confirmed.path("paymentSelfPay").asLong()).isEqualTo(10_000);
        assertThat(visit(treatment).payment()).isEqualTo("PAID");
    }

    private JsonNode confirmCoverage(String who, Long treatment, int status, Map<String, Object> body) throws Exception {
        return send(request(who, "/api/payment/coverage/" + treatment).PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), status);
    }

    private Long medicalType(String code, String name, long fee) throws Exception {
        return post(ADMIN, "/api/medicaltype", 201, Map.of("medicalTypeCode", code, "medicalTypeName", name, "medicalTypeFee", fee, "coverageKind", "COVERED"))
                .path("data").path("medicalTypeId").asLong();
    }

    private Long registerPatient(String name, int index) throws Exception {
        return post(RECEPTION, "/api/patient/register", 201, Map.of("patientName", name, "patientRrn", "001300-" + (9_000_700 + index),
                "patientGender", "F", "patientBirth", "1988-02-02", "patientEmail", "visit" + index + "@example.com",
                "patientTel", "010-0000-700" + index, "patientForeign", "N")).path("patientNo").asLong();
    }

    private Long startTreatment(Long checkIn) throws Exception {
        post(RECEPTION, "/api/check-in/" + checkIn + "/complete", 200, Map.of());
        Long treatment = post(DOCTOR, "/api/treatment", 201, Map.of("treatmentType", "OUTPATIENT", "doctorId", idOf(DOCTOR), "checkInId", checkIn))
                .path("treatmentId").asLong();
        post(DOCTOR, "/api/treatment/" + treatment + "/start", 200, Map.of());
        return treatment;
    }

    private void registerFee(Long treatment, Long medicalType, int quantity) throws Exception {
        post(RECEPTION, "/api/medicalfee/register?treatmentId=" + treatment, 201, Map.of("medicalTypeId", medicalType, "quantity", quantity));
    }

    private Long finishTreatment(Long treatment) throws Exception {
        post(DOCTOR, "/api/treatment/" + treatment + "/complete", 200, Map.of("comment", "경과 양호", "revisionNo", 0));
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < end) {
            List<Long> found = jdbc.queryForList("SELECT payment_id FROM payment WHERE treatment_id = ?", Long.class, treatment);
            if (!found.isEmpty()) {
                return found.get(0);
            }
            Thread.sleep(100);
        }
        throw new AssertionError("30초 안에 진료의 수납이 생기지 않았다");
    }

    private JsonNode complete(Long payment, JsonNode shown) throws Exception {
        return post(RECEPTION, "/api/payment/" + payment + "/complete", 200, Map.of("paymentMethod", "CASH",
                "confirmedSelfPay", shown.path("paymentSelfPay").asLong(), "confirmedRemainMoney", shown.path("paymentRemainMoney").asLong())).path("data");
    }

    private Visit visit(Long treatment) {
        return jdbc.queryForObject("SELECT c.check_in_status, t.treatment_status, "
                + "(SELECT GROUP_CONCAT(prescription_status) FROM prescription WHERE treatment_id = t.treatment_id AND patient_no = t.patient_no), "
                + "(SELECT GROUP_CONCAT(examination_result) FROM examination_result WHERE treatment_id = t.treatment_id AND patient_no = t.patient_no), "
                + "(SELECT GROUP_CONCAT(payment_status) FROM payment WHERE treatment_id = t.treatment_id AND patient_no = t.patient_no) "
                + "FROM treatments t JOIN check_in c ON c.check_in_id = t.check_in_id AND c.patient_no = t.patient_no WHERE t.treatment_id = ?",
                (row, index) -> new Visit(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5)), treatment);
    }

    private Money money(Long treatment) {
        List<String> receipts = jdbc.queryForList("SELECT CONCAT_WS(':', r.transaction_type, r.amount, r.payment_method, u.login_id) "
                + "FROM payment_transaction r JOIN payment p ON p.payment_id = r.payment_id LEFT JOIN `user` u ON u.id = r.actor_id "
                + "WHERE p.treatment_id = ? ORDER BY r.transaction_id", String.class, treatment);
        return jdbc.queryForObject("SELECT (SELECT SUM(medical_fee_amount * quantity) FROM medical_fee WHERE treatment_id = p.treatment_id), "
                + "p.payment_total_amount, p.payment_self_pay, p.payment_insurance_money, p.payment_current_money, p.payment_remain_money "
                + "FROM payment p WHERE p.treatment_id = ?",
                (row, index) -> new Money(row.getObject(1, Long.class), row.getObject(2, Long.class), row.getObject(3, Long.class),
                        row.getObject(4, Long.class), row.getObject(5, Long.class), row.getObject(6, Long.class), receipts), treatment);
    }

    private Long department() {
        return jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'INTERNAL'", Long.class);
    }

    private Long idOf(String loginId) {
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
    }

    private JsonNode get(String path) throws Exception {
        return send(request(RECEPTION, path).GET().build(), 200).path("data");
    }

    private JsonNode post(String loginId, String path, int status, Map<String, ?> body) throws Exception {
        return send(request(loginId, path).POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), status);
    }

    private JsonNode send(HttpRequest request, int status) throws Exception {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        JsonNode body = response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body());
        assertThat(response.statusCode()).as(request.method() + " " + request.uri().getPath() + " " + body.path("message").asText()).isEqualTo(status);
        return body;
    }

    private HttpRequest.Builder request(String loginId, String path) {
        String token = jdbc.queryForObject("SELECT id, role, intt_cd FROM `user` WHERE login_id = ?",
                (row, index) -> jwtUtil.generateAccessToken(row.getLong(1), row.getString(2), row.getString(3)).getValue(), loginId);
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json");
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
