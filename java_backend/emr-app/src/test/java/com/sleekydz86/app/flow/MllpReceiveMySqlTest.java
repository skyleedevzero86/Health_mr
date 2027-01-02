package com.sleekydz86.app.flow;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.fhir.hl7v2.mllp.MllpClient;
import com.sleekydz86.fhir.hl7v2.mllp.MllpFraming;
import com.sleekydz86.fhir.hl7v2.mllp.MllpSenderGate;
import com.sleekydz86.fhir.hl7v2.mllp.MllpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledOnMySqlTarget
class MllpReceiveMySqlTest extends ConsistencyMySqlTestSupport {

    private static final long RECORDER = 990_001L;
    private static final String KEY = UUID.randomUUID().toString() + UUID.randomUUID();
    private static final String OTHER_KEY = UUID.randomUUID().toString() + UUID.randomUUID();

    @Autowired
    private MllpServer server;
    @Autowired
    private MllpSenderGate gate;

    @DynamicPropertySource
    static void mllp(DynamicPropertyRegistry registry) {
        registry.add("interop.mllp.enabled", () -> "true");
        registry.add("interop.mllp.port", () -> "0");
        sender(registry, 0, "LAB", KEY, HOME);
        sender(registry, 1, "WARD", OTHER_KEY, OTHER);
    }

    private static void sender(DynamicPropertyRegistry registry, int index, String application, String key, String institution) {
        String prefix = "interop.mllp.senders[" + index + "].";
        registry.add(prefix + "application", () -> application);
        registry.add(prefix + "facility", () -> "HANBIT");
        registry.add(prefix + "key-sha256", () -> hash(key));
        registry.add(prefix + "institution", () -> institution);
        registry.add(prefix + "user-id", () -> String.valueOf(RECORDER));
    }

    @BeforeEach
    void addRecorder() {
        jdbc.update("INSERT INTO `user` (id, login_id, name, password, role, account_status, intt_cd, department_id) "
                + "SELECT ?, 'recorder', '한지우', 'unusable', 'MEDICAL_RECORDS', 'ACTIVE', ?, id FROM department LIMIT 1", RECORDER, HOME);
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, true FROM institution WHERE institution_code = ?", RECORDER, HOME);
    }

    @Test
    @DisplayName("허용한 곳이 맞는 열쇠로 보내면 받은 기록과 감사 기록이 그 병원으로 한 줄씩 남고 열쇠는 어디에도 남지 않는다")
    void acceptsKnownSender() throws Exception {
        // given when
        String ack = client().send(message("LAB", KEY, "C100", "홍길동"));

        // then
        assertThat(ack).contains("MSA|AA|C100").doesNotContain(KEY);
        assertThat(received()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT CONCAT_WS('|', user_id, action_type, entity_id) FROM audit_log WHERE entity_type = 'HL7_INBOUND'",
                String.class)).isEqualTo(RECORDER + "|HL7_RECEIVE|C100");
        assertThat(jdbc.queryForObject("SELECT after_data FROM audit_log WHERE entity_type = 'HL7_INBOUND'", String.class))
                .contains("institution=" + HOME).doesNotContain(KEY).doesNotContain("홍길동");
        assertThat(jdbc.queryForObject("SELECT payload_sha256 FROM hl7_inbound_messages", String.class))
                .isEqualTo(hash(message("LAB", "", "C100", "홍길동")));
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', intt_cd, status) FROM hl7_patient_change", String.class)).containsExactly(HOME + "|PENDING");
    }

    @Test
    @DisplayName("열쇠가 없거나 틀리거나 다른 곳의 것이거나 모르는 곳이면 같은 답으로 거절하고 아무것도 남기지 않는다")
    void refusesUnknownSender() throws Exception {
        // given
        List<String> messages = List.of(message("LAB", "", "C1", "홍길동"), message("LAB", KEY + "x", "C1", "홍길동"),
                message("LAB", OTHER_KEY, "C1", "홍길동"), message("lab", KEY, "C1", "홍길동"), message("NONE", KEY, "C1", "홍길동"));

        // when
        List<String> answers = new ArrayList<>();
        for (String message : messages) {
            answers.add(client().send(message).replaceAll("^MSH[^\r]*", ""));
        }

        // then
        assertThat(answers).hasSize(5).containsOnly("\rMSA|AR|C1|MSH-8 SENDER_NOT_ALLOWED\r");
        assertThat(received()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'HL7_INBOUND'", Integer.class)).isZero();
    }

    @Test
    @DisplayName("담당 직원이 정지되거나 직군이 바뀌거나 그 병원 소속이 아니면 거절하고 되돌리면 다시 받는다")
    void refusesWhenRecorderCannotReceive() throws Exception {
        // given
        String otherHospital = client().send(message("WARD", OTHER_KEY, "C1", "홍길동"));

        // when
        jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", RECORDER);
        String suspended = client().send(message("LAB", KEY, "C2", "홍길동"));
        jdbc.update("UPDATE `user` SET account_status = 'ACTIVE', role = 'NURSE' WHERE id = ?", RECORDER);
        String changedRole = client().send(message("LAB", KEY, "C2", "홍길동"));
        jdbc.update("UPDATE `user` SET role = 'MEDICAL_RECORDS' WHERE id = ?", RECORDER);
        String returned = client().send(message("LAB", KEY, "C2", "홍길동"));

        // then
        assertThat(List.of(otherHospital, suspended, changedRole)).allMatch(ack -> ack.contains("MSA|AR|"));
        assertThat(returned).contains("MSA|AA|C2");
        assertThat(received()).isEqualTo(1);
    }

    @Test
    @DisplayName("답을 받기 전에 끊겨 같은 메시지를 다시 보내도 한 줄만 남고 같은 답을 받으며 내용을 바꾸면 거절한다")
    void resendAfterDisconnectIsRecordedOnce() throws Exception {
        // given
        String message = message("LAB", KEY, "C300", "홍길동");
        try (Socket socket = new Socket("127.0.0.1", server.port())) {
            MllpFraming.write(socket.getOutputStream(), message);
        }
        try (Socket half = new Socket("127.0.0.1", server.port())) {
            half.getOutputStream().write(("\u000B" + message.substring(0, 60)).getBytes(StandardCharsets.UTF_8));
        }

        // when
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<String> answers = new ArrayList<>();
        try {
            List<Future<String>> sent = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                sent.add(pool.submit(() -> client().send(message)));
            }
            for (Future<String> answer : sent) {
                answers.add(answer.get());
            }
        } finally {
            pool.shutdownNow();
        }
        String changed = client().send(message("LAB", KEY, "C300", "김하늘"));

        // then
        assertThat(answers).hasSize(8).allMatch(ack -> ack.contains("MSA|AA|C300")).containsOnly(answers.get(0));
        assertThat(changed).contains("MSA|AE|C300").contains("DUPLICATE_ID_CONFLICT");
        assertThat(received()).isEqualTo(1);
    }

    @Test
    @DisplayName("웹 요청이 전용 접속의 이름을 닮은 글자나 잘리는 긴 이름으로 먼저 차지하지 못해 진짜 보낸 곳이 그대로 받는다")
    void webCannotTakeReservedName() throws Exception {
        // given
        List<String> disguised = List.of("LAB", "lab", "ŁAB", "ＬＡＢ", "LAB" + "\u00AD".repeat(47) + "X");

        // when
        List<String> answers = disguised.stream().map(name -> gate.refuseIfReserved(message(name, "", "C1", "김하늘"))).toList();
        List<Integer> sameInDatabase = disguised.stream().map(name -> jdbc.queryForObject(
                "SELECT COUNT(*) FROM (SELECT ? COLLATE utf8mb4_0900_ai_ci AS name) sent WHERE LEFT(name, 50) = 'LAB'", Integer.class, name)).toList();
        String real = client().send(message("LAB", KEY, "C1", "홍길동"));

        // then
        assertThat(sameInDatabase).as("데이터베이스가 같은 이름으로 보는 것").containsOnly(1);
        assertThat(answers).hasSize(5).allMatch(answer -> answer != null && answer.contains("MSA|AR|C1"));
        assertThat(real).contains("MSA|AA|C1");
    }

    @Test
    @DisplayName("두 병원의 보낸 곳이 각각 자기 병원으로 기록되고 병원 사용이 중지되면 거절한다")
    void keepsHospitalsApart() throws Exception {
        // given
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, false FROM institution WHERE institution_code = ?", RECORDER, OTHER);

        // when
        String home = client().send(message("LAB", KEY, "C1", "홍길동"));
        String other = client().send(message("WARD", OTHER_KEY, "C1", "홍길동"));
        jdbc.update("UPDATE institution SET is_active = false WHERE institution_code = ?", OTHER);
        String closed = client().send(message("WARD", OTHER_KEY, "C2", "홍길동"));
        jdbc.update("UPDATE institution SET is_active = true WHERE institution_code = ?", OTHER);

        // then
        assertThat(List.of(home, other)).allMatch(ack -> ack.contains("MSA|AA|C1"));
        assertThat(closed).contains("MSA|AR|C2");
        assertThat(jdbc.queryForList("SELECT SUBSTRING_INDEX(SUBSTRING_INDEX(after_data, 'institution=', -1), ' ', 1) FROM audit_log "
                + "WHERE entity_type = 'HL7_INBOUND' ORDER BY id", String.class)).containsExactly(HOME, OTHER);
    }

    private MllpClient client() {
        return new MllpClient("127.0.0.1", server.port(), 10_000, 100_000);
    }

    private int received() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM hl7_inbound_messages", Integer.class);
    }

    private static String message(String application, String key, String controlId, String name) {
        return "MSH|^~\\&|" + application + "|HANBIT|HEALTH_MR|HANBIT|20261231163005|" + key + "|ADT^A04|" + controlId
                + "|P|2.5.1\rPID|1||1^^^X||" + name + "|||M\r";
    }

    private static String hash(String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
