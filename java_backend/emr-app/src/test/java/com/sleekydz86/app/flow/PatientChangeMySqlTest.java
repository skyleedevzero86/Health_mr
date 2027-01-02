package com.sleekydz86.app.flow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.app.testsupport.RejectionReasons;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.fhir.hl7v2.Hl7v2InboundService;
import com.sleekydz86.fhir.patientchange.ApplyPatientChangeRequest;
import com.sleekydz86.fhir.patientchange.PatientChangeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = {EmrApplication.class, ConsistencyMySqlTestSupport.RedisMocks.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "app.scheduling.enabled=false",
                "spring.mail.host=127.0.0.1", "spring.mail.port=1"})
@EnabledOnMySqlTarget
@ExtendWith(RejectionReasons.class)
class PatientChangeMySqlTest extends ConsistencyMySqlTestSupport {

    private record Reply(int status, JsonNode body) {
    }

    private static final String LIST = "/api/interop/hl7v2/patient-changes";
    private static final String OLD = "남도현";
    private static final String NEW = "남도윤";
    private static final DateTimeFormatter HL7_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Value("${local.server.port}")
    private int serverPort;
    @Autowired
    private JwtUtil jwtUtil;
    @Autowired
    private Hl7v2InboundService inboundService;
    @Autowired
    private PatientChangeService changeService;
    @Autowired
    private org.springframework.transaction.support.TransactionTemplate transactions;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    private Long records;
    private Long colleague;
    private Long otherRecords;
    private Long patientNo;

    @BeforeEach
    void prepare() {
        records = staff(HOME, "records-kim", "MEDICAL_RECORDS");
        colleague = staff(HOME, "records-lee", "MEDICAL_RECORDS");
        otherRecords = staff(OTHER, "records-han", "MEDICAL_RECORDS");
        patientNo = patient();
    }

    @Test
    @DisplayName("받은 이름은 바로 바뀌지 않고 의무기록 직원이 확인한 뒤에만 바뀌며 생년월일과 성별과 연락처는 그대로다")
    void nameChangesOnlyAfterApproval() throws Exception {
        // given
        String others = others(patientNo);
        receive(records, "C1", minutesAgo(5), "77^^^LAB&1.2.3&ISO^MR~" + ours(), NEW, "19900101", "M");
        String nameAfterReceive = name(patientNo);
        long change = pending(records, 1).get(0);

        // when
        JsonNode shown = get(records, LIST + "/" + change).body();
        Reply applied = apply(records, change, OLD, false);

        // then
        assertThat(nameAfterReceive).isEqualTo(OLD);
        assertThat(shown.path("current").path("name").asText()).isEqualTo(OLD);
        assertThat(shown.path("received").path("name").asText()).isEqualTo(NEW);
        assertThat(List.of(shown.path("birth").asText(), shown.path("gender").asText())).containsOnly("SAME");
        assertThat(shown.path("block").isNull()).isTrue();
        assertThat(applied.status()).isEqualTo(204);
        assertThat(name(patientNo)).isEqualTo(NEW);
        assertThat(others(patientNo)).isEqualTo(others);
        JsonNode done = get(records, LIST + "/" + change).body();
        assertThat(done.path("status").asText()).isEqualTo("APPLIED");
        assertThat(done.path("previousName").asText()).isEqualTo(OLD);
        assertThat(done.path("decidedBy").asLong()).isEqualTo(records);
        assertThat(pending(records, 0)).isEmpty();
    }

    @Test
    @DisplayName("받은 이름과 생년월일은 암호로만 저장되고 목록과 감사 기록에는 나오지 않으며 누가 무엇을 확인했는지 남는다")
    void personalDataStaysEncryptedAndAuditRemains() throws Exception {
        // given
        receive(records, "C1", minutesAgo(5), ours(), NEW, "19900101", "M");
        long change = pending(records, 1).get(0);

        // when
        get(records, LIST + "/" + change);
        apply(records, change, OLD, false);
        receive(records, "C2", minutesAgo(1), ours(), OLD, "19900101", "M");
        long second = pending(records, 1).get(0);
        Reply rejected = post(colleague, LIST + "/" + second + "/reject", Map.of("reason", "보낸 곳에 확인하니 잘못 보냄"));

        // then
        assertThat(rejected.status()).isEqualTo(204);
        assertThat(name(patientNo)).isEqualTo(NEW);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', received_name, received_birth, previous_name) FROM hl7_patient_change", String.class))
                .hasSize(2).noneMatch(row -> row.contains("남도") || row.contains("1990"));
        assertThat(get(records, LIST + "?status=APPLIED").body().toString()).contains("\"patientNo\":" + patientNo).doesNotContain("남도").doesNotContain("1990-01-01");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', user_id, action_type, entity_type, entity_id) FROM audit_log "
                + "WHERE entity_type IN ('HL7_PATIENT_CHANGE', 'Patient') AND user_id IN (" + records + ", " + colleague + ") ORDER BY id", String.class))
                .containsExactly(records + "|READ|Patient|" + patientNo, records + "|READ|HL7_PATIENT_CHANGE|" + change,
                        records + "|UPDATE|Patient|" + patientNo, records + "|HL7_PATIENT_APPLY|HL7_PATIENT_CHANGE|" + change,
                        colleague + "|HL7_PATIENT_REJECT|HL7_PATIENT_CHANGE|" + second);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', before_data, after_data, reason) FROM audit_log", String.class))
                .noneMatch(row -> row.contains("남도") || row.contains("1990"));
    }

    @Test
    @DisplayName("생년월일이나 성별 하나가 다르면 다르다고 보여 주고 본인 확인 표시가 있어야 이름만 바꾸며 둘 다 맞지 않으면 막는다")
    void differencesAreShownAndNeverApplied() throws Exception {
        // given
        String others = others(patientNo);
        receive(records, "C1", minutesAgo(9), ours(), NEW, "19910203", "M");
        long birthDiffers = pending(records, 1).get(0);
        JsonNode shown = get(records, LIST + "/" + birthDiffers).body();

        // when
        Reply unconfirmed = apply(records, birthDiffers, OLD, false);
        String kept = name(patientNo);
        Reply confirmed = apply(records, birthDiffers, OLD, true);
        receive(records, "C2", minutesAgo(8), ours(), OLD, "19910203", "F");
        long bothDiffer = pending(records, 1).get(0);
        Reply blocked = apply(records, bothDiffer, NEW, true);
        receive(records, "C3", minutesAgo(7), ours(), OLD, "", "");
        long nothingToCompare = pending(records, 2).get(0);
        Reply unknown = apply(records, nothingToCompare, NEW, true);

        // then
        assertThat(List.of(shown.path("birth").asText(), shown.path("gender").asText())).containsExactly("DIFFERENT", "SAME");
        assertThat(shown.path("needsConfirmation").asBoolean()).isTrue();
        assertThat(unconfirmed.status()).isEqualTo(400);
        assertThat(kept).isEqualTo(OLD);
        assertThat(confirmed.status()).isEqualTo(204);
        assertThat(List.of(blocked.status(), unknown.status())).containsOnly(400);
        assertThat(get(records, LIST + "/" + bothDiffer).body().path("block").asText()).isEqualTo("PERSON_UNCLEAR");
        assertThat(name(patientNo)).isEqualTo(NEW);
        assertThat(others(patientNo)).isEqualTo(others);
    }

    @Test
    @DisplayName("우리 환자 번호가 아니거나 없는 번호거나 다른 병원 환자거나 이름이 온전하지 않으면 반영을 막는다")
    void uncertainIdentityIsBlocked() throws Exception {
        // given
        enter(OTHER);
        Long stranger = patient();
        enter(HOME);
        String divided = "PID|1||" + ours() + "||남^도윤||19900101|M";
        List<String> persons = List.of(pid(patientNo + "^^^LAB^MR", NEW), pid(String.valueOf(patientNo), NEW),
                pid(ours() + "~" + stranger + "^^^HEALTH_MR^MR", NEW), pid("99999999^^^HEALTH_MR^MR", NEW),
                pid(stranger + "^^^HEALTH_MR^MR", NEW), divided, pid(ours(), "\"\""), pid(ours(), "남".repeat(51)),
                pid(ours(), NEW) + "\r" + pid(ours(), "김하늘"), pid(patientNo + "^^^HEALTH_MR\\^MR", NEW), pid(patientNo + "^^^HEALTH_MR&1.2.3&ISO^MR", NEW),
                pid(ours() + "~~" + stranger + "^^^HEALTH_MR^MR", NEW), pid("1~".repeat(20_000) + ours(), NEW),
                pid(ours(), "남\\X0D\\도윤"), pid(ours(), "남&도윤"));
        List<String> blocks = new ArrayList<>();
        List<Integer> refused = new ArrayList<>();

        // when
        for (int i = 0; i < persons.size(); i++) {
            String ack = receive(records, message("C" + i, minutesAgo(5), persons.get(i)));
            assertThat(ack).contains("MSA|AA|");
            long change = pending(records, i + 1).get(0);
            blocks.add(get(records, LIST + "/" + change).body().path("block").asText());
            refused.add(apply(records, change, OLD, true).status());
        }

        // then
        assertThat(blocks).containsExactly("IDENTITY_UNCLEAR", "IDENTITY_UNCLEAR", "IDENTITY_UNCLEAR", "PATIENT_NOT_FOUND",
                "PATIENT_NOT_FOUND", "NAME_UNCLEAR", "NAME_UNCLEAR", "NAME_UNCLEAR", "IDENTITY_UNCLEAR",
                "IDENTITY_UNCLEAR", "IDENTITY_UNCLEAR", "IDENTITY_UNCLEAR", "IDENTITY_UNCLEAR", "NAME_UNCLEAR", "NAME_UNCLEAR");
        assertThat(refused).containsOnly(400);
        assertThat(List.of(name(patientNo), name(stranger))).containsOnly(OLD);
    }

    @Test
    @DisplayName("같은 메시지를 다시 받아도 확인 기록은 하나고 반영한 뒤 다시 받아도 되살아나지 않으며 이름이 이미 같으면 대기에 올리지 않는다")
    void resendDoesNotRepeat() throws Exception {
        // given
        String first = message("C1", minutesAgo(5), pid(ours(), NEW));
        String ack = receive(records, first);

        // when
        String again = receive(records, first);
        long change = pending(records, 1).get(0);
        int applied = apply(records, change, OLD, false).status();
        int repeated = apply(records, change, OLD, false).status();
        String afterApply = receive(records, first);
        receive(records, "C2", minutesAgo(3), ours(), NEW, "19900101", "M");

        // then
        assertThat(List.of(again, afterApply)).containsOnly(ack);
        assertThat(List.of(applied, repeated)).containsExactly(204, 409);
        assertThat(pending(records, 0)).isEmpty();
        assertThat(jdbc.queryForList("SELECT status FROM hl7_patient_change ORDER BY change_id", String.class)).containsExactly("APPLIED", "UNCHANGED");
        assertThat(name(patientNo)).isEqualTo(NEW);
    }

    @Test
    @DisplayName("늦게 도착한 옛 메시지와 보낸 시각을 믿을 수 없는 메시지는 반영되지 않고 나중 것을 반영하지 않기로 하면 앞 것을 쓸 수 있다")
    void orderIsKept() throws Exception {
        // given
        receive(records, "C1", minutesAgo(1), ours(), "남도하", "19900101", "M");
        long newer = pending(records, 1).get(0);
        receive(records, "C2", minutesAgo(9), ours(), NEW, "19900101", "M");
        long older = pending(records, 2).get(0);

        // when
        Reply late = apply(records, older, OLD, false);
        String shown = get(records, LIST + "/" + older).body().path("block").asText();
        post(records, LIST + "/" + newer + "/reject", Map.of("reason", "보낸 곳에 확인하니 잘못 보냄"));
        Reply afterReject = apply(records, older, OLD, false);
        List<Integer> untrusted = new ArrayList<>();
        for (String time : List.of("", LocalDateTime.now().format(DateTimeFormatter.BASIC_ISO_DATE), LocalDateTime.now().plusDays(1).format(HL7_TIME))) {
            receive(records, message("D" + untrusted.size(), time, pid(ours(), OLD)));
            untrusted.add(apply(records, pending(records, untrusted.size() + 1).get(0), NEW, false).status());
        }

        // then
        assertThat(late.status()).isEqualTo(400);
        assertThat(shown).isEqualTo("NEWER_RECEIVED");
        assertThat(afterReject.status()).isEqualTo(204);
        assertThat(untrusted).containsExactly(400, 400, 400);
        assertThat(name(patientNo)).isEqualTo(NEW);
    }

    @Test
    @DisplayName("여러 직원이 동시에 반영해도 한 번만 바뀌고 기록도 하나며 나머지는 이미 확인했다고 거절된다")
    void concurrentApprovalHappensOnce() throws Exception {
        // given
        receive(records, "C1", minutesAgo(5), ours(), NEW, "19900101", "M");
        long change = pending(records, 1).get(0);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Integer> answers = new ArrayList<>();

        // when
        try {
            List<Future<Integer>> sent = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                Long user = i % 2 == 0 ? records : colleague;
                sent.add(pool.submit(() -> apply(user, change, OLD, false).status()));
            }
            for (Future<Integer> answer : sent) {
                answers.add(answer.get());
            }
        } finally {
            pool.shutdownNow();
        }

        // then
        assertThat(answers).containsExactlyInAnyOrder(204, 409, 409, 409, 409, 409, 409, 409);
        assertThat(name(patientNo)).isEqualTo(NEW);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type IN ('HL7_PATIENT_APPLY')", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'Patient' AND action_type = 'UPDATE'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("반영하는 중에 들어온 더 나중 정보는 반영이 끝나기를 기다렸다가 바뀐 이름과 견주어 대기에 남는다")
    void messageDuringApprovalIsNotLost() throws Exception {
        // given
        receive(records, "C1", minutesAgo(5), ours(), NEW, "19900101", "M");
        long change = pending(records, 1).get(0);
        ExecutorService pool = Executors.newSingleThreadExecutor();

        // when
        try {
            Future<String> later = transactions.execute(status -> {
                changeService.apply(records, change, new ApplyPatientChangeRequest(OLD, false));
                Future<String> sent = pool.submit(() -> receive(records, "C2", minutesAgo(1), ours(), OLD, "19900101", "M"));
                settle(sent);
                return sent;
            });
            later.get();
        } finally {
            pool.shutdownNow();
        }

        // then
        assertThat(name(patientNo)).isEqualTo(NEW);
        long newest = pending(records, 1).get(0);
        assertThat(apply(records, newest, NEW, false).status()).isEqualTo(204);
        assertThat(name(patientNo)).isEqualTo(OLD);
    }

    @Test
    @DisplayName("더 나중 정보를 받는 중에 온 반영은 수신이 끝나기를 기다렸다가 거절된다")
    void approvalDuringReceiptSeesTheLaterMessage() throws Exception {
        // given
        receive(records, "C1", minutesAgo(5), ours(), NEW, "19900101", "M");
        long change = pending(records, 1).get(0);
        ExecutorService pool = Executors.newSingleThreadExecutor();

        // when
        Reply answer;
        try {
            Future<Reply> asked = transactions.execute(status -> {
                receive(records, "C2", minutesAgo(1), ours(), "남도하", "19900101", "M");
                Future<Reply> sent = pool.submit(() -> apply(records, change, OLD, false));
                settle(sent);
                return sent;
            });
            answer = asked.get();
        } finally {
            pool.shutdownNow();
        }

        // then
        assertThat(answer.status()).isEqualTo(400);
        assertThat(name(patientNo)).isEqualTo(OLD);
        assertThat(pending(records, 2)).contains(change);
    }

    @Test
    @DisplayName("나중에 받은 정보의 보낸 시각을 믿을 수 없으면 앞 정보도 바로 반영하지 않고 나중 것을 반영하지 않기로 해야 쓸 수 있다")
    void untrustedLaterMessageHoldsTheEarlierOne() throws Exception {
        // given
        receive(records, "C1", minutesAgo(5), ours(), NEW, "19900101", "M");
        long first = pending(records, 1).get(0);
        receive(records, message("C2", "", pid(ours(), "남도하")));
        long second = pending(records, 2).get(0);

        // when
        Reply held = apply(records, first, OLD, false);
        String block = get(records, LIST + "/" + first).body().path("block").asText();
        post(records, LIST + "/" + second + "/reject", Map.of("reason", "보낸 곳에 확인하니 잘못 보냄"));
        Reply released = apply(records, first, OLD, false);

        // then
        assertThat(held.status()).isEqualTo(400);
        assertThat(block).isEqualTo("NEWER_RECEIVED");
        assertThat(released.status()).isEqualTo(204);
    }

    @Test
    @DisplayName("확인 기록을 남기지 못하면 받은 기록도 남지 않고 다시 보내면 정상으로 받는다")
    void failedRecordCanBeSentAgain() throws Exception {
        // given
        String sent = message("C1", minutesAgo(5), pid(ours(), NEW));
        jdbc.execute("ALTER TABLE hl7_patient_change ADD CONSTRAINT chk_stop_record CHECK (status <> 'PENDING')");

        // when
        Throwable failed;
        try {
            failed = catchThrowable(() -> inboundService.receive(records, sent));
        } finally {
            jdbc.execute("ALTER TABLE hl7_patient_change DROP CHECK chk_stop_record");
        }
        Integer kept = jdbc.queryForObject("SELECT COUNT(*) FROM hl7_inbound_messages", Integer.class);
        receive(records, sent);

        // then
        assertThat(failed).hasStackTraceContaining("chk_stop_record");
        assertThat(kept).isZero();
        assertThat(pending(records, 1)).hasSize(1);
    }

    @Test
    @DisplayName("확인한 이름이 그사이 바뀌었으면 거절하고 반영 도중 실패하면 이름과 상태와 기록이 모두 되돌아가며 다시 반영할 수 있다")
    void failureLeavesNothingHalfDone() throws Exception {
        // given
        receive(records, "C1", minutesAgo(5), ours(), NEW, "19900101", "M");
        long change = pending(records, 1).get(0);
        Reply stale = apply(records, change, "다른이름", false);
        jdbc.execute("ALTER TABLE audit_log ADD CONSTRAINT chk_stop_apply CHECK (action_type <> 'HL7_PATIENT_APPLY')");

        // when
        Throwable failed;
        try {
            failed = catchThrowable(() -> changeService.apply(records, change, new ApplyPatientChangeRequest(OLD, false)));
        } finally {
            jdbc.execute("ALTER TABLE audit_log DROP CHECK chk_stop_apply");
        }
        String nameAfterFailure = name(patientNo);
        String statusAfterFailure = jdbc.queryForObject("SELECT CONCAT_WS('|', status, previous_name, decided_by) FROM hl7_patient_change", String.class);
        int changes = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'UPDATE' AND entity_type = 'Patient'", Integer.class);
        Reply again = apply(records, change, OLD, false);

        // then
        assertThat(stale.status()).isEqualTo(409);
        assertThat(failed).hasStackTraceContaining("chk_stop_apply");
        assertThat(nameAfterFailure).isEqualTo(OLD);
        assertThat(statusAfterFailure).isEqualTo("PENDING");
        assertThat(changes).isZero();
        assertThat(again.status()).isEqualTo(204);
        assertThat(name(patientNo)).isEqualTo(NEW);
    }

    @Test
    @DisplayName("다른 병원 직원은 기록을 볼 수도 반영할 수도 없고 의무기록이 아닌 직원은 거절되며 다른 병원이 먼저 받은 번호는 받았다고 답하지 않는다")
    void otherHospitalsAndRolesAreRefused() throws Exception {
        // given
        String sent = message("C1", minutesAgo(5), pid(ours(), NEW));
        receive(records, sent);
        long change = pending(records, 1).get(0);
        String path = LIST + "/" + change;

        // when
        List<Integer> foreign = List.of(get(otherRecords, path).status(), apply(otherRecords, change, OLD, true).status(),
                post(otherRecords, path + "/reject", Map.of("reason", "확인")).status());
        List<Integer> roles = new ArrayList<>();
        for (String role : List.of("DOCTOR", "NURSE", "STAFF", "PHARMACIST")) {
            Long user = staff(HOME, "user-" + role, role);
            roles.addAll(List.of(get(user, LIST).status(), get(user, path).status(), apply(user, change, OLD, true).status(),
                    post(user, path + "/reject", Map.of("reason", "확인")).status()));
        }
        int emptyReason = post(records, path + "/reject", Map.of("reason", " ")).status();
        int tooMany = get(records, LIST + "?size=101").status();
        enter(OTHER);
        String otherAck = inboundService.receive(otherRecords, sent);
        enter(HOME);

        // then
        assertThat(pending(otherRecords, 0)).isEmpty();
        assertThat(foreign).containsOnly(404);
        assertThat(roles).hasSize(16).containsOnly(403);
        assertThat(List.of(emptyReason, tooMany)).containsOnly(400);
        assertThat(otherAck).contains("MSA|AE|C1").contains("DUPLICATE_ID_CONFLICT");
        assertThat(name(patientNo)).isEqualTo(OLD);
        assertThat(pending(records, 1)).containsExactly(change);
    }

    private static void settle(Future<?> work) {
        long end = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (!work.isDone() && System.nanoTime() < end) {
            java.util.concurrent.locks.LockSupport.parkNanos(20_000_000);
        }
    }

    private String receive(Long user, String controlId, LocalDateTime sentAt, String identifier, String name, String birth, String gender) {
        return receive(user, message(controlId, sentAt, "PID|1||" + identifier + "||" + name + "||" + birth + "|" + gender));
    }

    private String receive(Long user, String message) {
        enter(HOME);
        String ack = inboundService.receive(user, message);
        assertThat(ack).contains("MSA|AA|");
        return ack;
    }

    private String ours() {
        return patientNo + "^^^HEALTH_MR^MR";
    }

    private static String pid(String identifier, String name) {
        return "PID|1||" + identifier + "||" + name + "||19900101|M";
    }

    private static String message(String controlId, LocalDateTime sentAt, String persons) {
        return message(controlId, sentAt.format(HL7_TIME), persons);
    }

    private static String message(String controlId, String sentAt, String persons) {
        return "MSH|^~\\&|LAB|SEOUL|HEALTH_MR|HANBIT|" + sentAt + "||ADT^A04|" + controlId + "|P|2.5.1\r" + persons + "\r";
    }

    private static LocalDateTime minutesAgo(int minutes) {
        return LocalDateTime.now().minusMinutes(minutes);
    }

    private List<Long> pending(Long user, int expected) throws Exception {
        Reply reply = get(user, LIST);
        assertThat(reply.status()).isEqualTo(200);
        List<Long> found = new ArrayList<>();
        reply.body().path("content").forEach(row -> found.add(row.path("changeId").asLong()));
        assertThat(found).hasSize(expected);
        return found;
    }

    private String name(Long number) {
        return jdbc.queryForObject("SELECT patient_name FROM patient WHERE patient_no = ?", String.class, number);
    }

    private String others(Long number) {
        return jdbc.queryForObject("SELECT CONCAT_WS('|', patient_birth, patient_gender, patient_address, patient_rrn, patient_tel, patient_email, "
                + "rrn_hmac, tel_hmac, email_hmac, intt_cd) FROM patient WHERE patient_no = ?", String.class, number);
    }

    private Reply apply(Long user, long change, String currentName, boolean confirmed) throws Exception {
        return post(user, LIST + "/" + change + "/apply", Map.of("currentName", currentName, "personConfirmed", confirmed));
    }

    private Reply get(Long user, String path) throws Exception {
        return read(request(user, path).GET().build());
    }

    private Reply post(Long user, String path, Object body) throws Exception {
        return read(request(user, path).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build());
    }

    private Reply read(HttpRequest request) throws Exception {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(), response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body()));
    }

    private HttpRequest.Builder request(Long user, String path) {
        String token = jdbc.queryForObject("SELECT id, role, intt_cd FROM `user` WHERE id = ?",
                (row, index) -> jwtUtil.generateAccessToken(row.getLong(1), row.getString(2), row.getString(3)).getValue(), user);
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + token);
    }

    private Long staff(String institution, String loginId, String role) {
        jdbc.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                + "SELECT ?, '서지안', 'unusable', ?, 'ACTIVE', ?, id FROM department WHERE department_code = 'INTERNAL'", loginId, role, institution);
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) SELECT u.id, i.institution_id, true "
                + "FROM `user` u JOIN institution i ON i.institution_code = ? WHERE u.login_id = ?", institution, loginId);
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
    }
}
