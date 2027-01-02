package com.sleekydz86.app.flow;

import com.sleekydz86.app.testsupport.RejectionReasons;
import org.junit.jupiter.api.extension.ExtendWith;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = {EmrApplication.class, ConsistencyMySqlTestSupport.RedisMocks.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "app.scheduling.enabled=false",
                "spring.mail.host=127.0.0.1", "spring.mail.port=1"})
@EnabledOnMySqlTarget
@ExtendWith(RejectionReasons.class)
class ClinicalRecordGuardMySqlTest extends ConsistencyMySqlTestSupport {

    private record Reply(int status, JsonNode body) {
    }

    private record Act(String method, String path, Object body) {
    }

    private static final String NOTE = "환자가 말한 증상과 진찰 내용";

    @Value("${local.server.port}")
    private int serverPort;
    @Autowired
    private JwtUtil jwtUtil;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, byte[]> files = new ConcurrentHashMap<>();

    private Long owner;
    private Long colleague;
    private Long nurse;
    private Long desk;
    private Long records;
    private Long stranger;
    private Long patientNo;

    @BeforeEach
    void prepare() {
        owner = doctor();
        colleague = staff("doctor-seo", "DOCTOR");
        nurse = staff("nurse-han", "NURSE");
        desk = staff("desk-choi", "STAFF");
        records = staff("records-kim", "MEDICAL_RECORDS");
        stranger = jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, "doctor-" + OTHER);
        jdbc.update("INSERT INTO consent_templates (template_code, version_no, title, body_text, sections_json, checks_json, status, "
                + "created_by, created_at, published_at) VALUES ('SURGERY', 1, '수술 동의서', '수술 전에 읽어 주세요', "
                + "'[{\"key\":\"purpose\",\"label\":\"수술 목적\"}]', '[{\"key\":\"c1\",\"text\":\"설명을 들었습니다\",\"required\":true}]', "
                + "'PUBLISHED', ?, NOW(6), NOW(6))", owner);
        patientNo = patient();
        files.clear();
        doAnswer(call -> files.put(call.getArgument(0), call.<byte[]>getArgument(1).clone()))
                .when(documentObjectStorage).put(anyString(), any(), anyString());
        when(documentObjectStorage.get(anyString())).thenAnswer(call -> files.get(call.<String>getArgument(0)).clone());
    }

    @Test
    @DisplayName("원무 직원이 서버에 직접 요청해도 진료를 완료하거나 소견을 남길 수 없다")
    void receptionCannotComplete() throws Exception {
        // given
        Long treatment = started();

        // when
        Reply completed = complete(desk, treatment, "원무가 적은 소견", revision(treatment));
        Reply nursed = complete(nurse, treatment, "간호사가 적은 소견", revision(treatment));

        // then
        assertThat(List.of(completed.status(), nursed.status())).containsOnly(403);
        assertThat(state(treatment)).isEqualTo("IN_PROGRESS:" + owner + ":없음");
    }

    @Test
    @DisplayName("담당의가 아닌 의사는 소견을 고치거나 진료를 완료할 수 없고 담당의는 할 수 있다")
    void onlyTheAssignedDoctorWrites() throws Exception {
        // given
        Long treatment = started();
        assertThat(change(owner, treatment, Map.of("comment", NOTE)).status()).isEqualTo(200);

        // when
        Reply changed = change(colleague, treatment, Map.of("comment", "다른 의사의 소견"));
        Reply completed = complete(colleague, treatment, "다른 의사의 소견", revision(treatment));
        String kept = state(treatment);
        Reply finished = complete(owner, treatment, "경과 양호", revision(treatment));

        // then
        assertThat(List.of(changed.status(), completed.status())).containsOnly(403);
        assertThat(kept).isEqualTo("IN_PROGRESS:" + owner + ":" + NOTE);
        assertThat(finished.status()).isEqualTo(200);
        assertThat(state(treatment)).isEqualTo("COMPLETED:" + owner + ":경과 양호");
    }

    @Test
    @DisplayName("진료를 고치거나 완료하거나 취소한 기록과 거절된 기록에 어느 진료인지 남는다")
    void auditNamesTheTreatment() throws Exception {
        // given
        Long treatment = started();
        Long other = started();

        // when
        change(owner, treatment, Map.of("comment", NOTE));
        complete(colleague, treatment, "다른 의사의 소견", revision(treatment));
        complete(owner, treatment, "경과 양호", revision(treatment));
        send(owner, new Act("POST", "/api/treatment/" + other + "/cancel", null));

        // then
        String audits = "SELECT CONCAT_WS('|', user_id, action_type, before_data) FROM audit_log WHERE entity_type = 'TreatmentController' ORDER BY 1";
        for (int i = 0; i < 100 && jdbc.queryForList(audits, String.class).size() < 4; i++) {
            Thread.sleep(50);
        }
        assertThat(jdbc.queryForList(audits, String.class)).containsExactlyInAnyOrder(owner + "|UPDATE|" + treatment,
                colleague + "|UPDATE|" + treatment, owner + "|UPDATE|" + treatment, owner + "|DELETE|" + other);
    }

    @Test
    @DisplayName("먼저 연 화면의 소견은 그사이 저장된 소견을 덮지 못하고 다시 읽으면 저장된다")
    void staleNoteIsRefused() throws Exception {
        // given
        Long treatment = started();
        Object opened = revision(treatment);
        assertThat(change(owner, treatment, Map.of("comment", NOTE)).status()).isEqualTo(200);

        // when
        Reply staleChange = send(owner, new Act("PUT", "/api/treatment/" + treatment, body("comment", "늦게 온 소견", "revisionNo", opened)));
        Reply staleComplete = complete(owner, treatment, "늦게 온 소견", opened);
        String kept = state(treatment);
        Reply again = complete(owner, treatment, "다시 읽고 쓴 소견", revision(treatment));

        // then
        assertThat(List.of(staleChange.status(), staleComplete.status())).containsOnly(409);
        assertThat(kept).isEqualTo("IN_PROGRESS:" + owner + ":" + NOTE);
        assertThat(again.status()).isEqualTo(200);
        assertThat(state(treatment)).isEqualTo("COMPLETED:" + owner + ":다시 읽고 쓴 소견");
    }

    @Test
    @DisplayName("같은 수정 번호로 두 소견이 동시에 오면 하나만 저장되고 나머지는 다시 읽으라고 알린다")
    void sameRevisionIsSavedOnce() throws Exception {
        // given
        Long treatment = started();
        Object opened = revision(treatment);
        List<Reply> replies = new ArrayList<>();

        // when
        List<Thread> threads = List.of("첫 번째 창", "두 번째 창").stream().map(note -> Thread.ofPlatform().start(() -> {
            Reply reply = quietly(owner, new Act("PUT", "/api/treatment/" + treatment, body("comment", note, "revisionNo", opened)));
            synchronized (replies) {
                replies.add(reply);
            }
        })).toList();
        for (Thread thread : threads) {
            thread.join(30_000);
        }

        // then
        assertThat(replies).extracting(Reply::status).containsExactlyInAnyOrder(200, 409);
    }

    @Test
    @DisplayName("수정 번호 없이 온 소견과 완료는 저장하지 않는다")
    void revisionIsRequired() throws Exception {
        // given
        Long treatment = started();

        // when
        Reply changed = send(owner, new Act("PUT", "/api/treatment/" + treatment, body("comment", NOTE)));
        Reply completed = send(owner, new Act("POST", "/api/treatment/" + treatment + "/complete", body("comment", NOTE)));

        // then
        assertThat(List.of(changed.status(), completed.status())).containsOnly(400);
        assertThat(state(treatment)).isEqualTo("IN_PROGRESS:" + owner + ":없음");
    }

    @Test
    @DisplayName("담당의가 사유를 적어 인계하면 새 담당의만 소견을 쓰고 누가 누구에게 왜 넘겼는지 남는다")
    void ownerHandsOver() throws Exception {
        // given
        Long treatment = started();
        assertThat(change(owner, treatment, Map.of("comment", NOTE)).status()).isEqualTo(200);

        // when
        Reply silent = change(owner, treatment, Map.of("doctorId", colleague));
        Reply handed = change(owner, treatment, Map.of("doctorId", colleague, "handoverReason", "오후 수술"));
        Reply former = complete(owner, treatment, "예전 담당의", revision(treatment));
        String kept = state(treatment);
        Reply finished = complete(colleague, treatment, "인계받아 진찰", revision(treatment));

        // then
        assertThat(silent.status()).isEqualTo(400);
        assertThat(handed.status()).isEqualTo(200);
        assertThat(former.status()).isEqualTo(403);
        assertThat(kept).isEqualTo("IN_PROGRESS:" + colleague + ":" + NOTE);
        assertThat(finished.status()).isEqualTo(200);
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', user_id, before_data, after_data) FROM audit_log WHERE action_type = 'HANDOVER' "
                + "AND entity_id = ?", String.class, String.valueOf(treatment))).singleElement().asString()
                .startsWith(owner + "|").contains(String.valueOf(colleague), "오후 수술");
    }

    @Test
    @DisplayName("담당의가 일할 수 있으면 다른 의사가 진료를 가져가거나 남에게 넘길 수 없다")
    void othersCannotTakeOverWhileTheDoctorWorks() throws Exception {
        // given
        Long treatment = started();

        // when
        Reply taken = change(colleague, treatment, Map.of("doctorId", colleague, "handoverReason", "제가 보겠습니다"));

        // then
        assertThat(taken.status()).isEqualTo(403);
        assertThat(state(treatment)).isEqualTo("IN_PROGRESS:" + owner + ":없음");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"계정 정지", "이 병원에서만 정지", "휴진"})
    @DisplayName("담당의가 정지되거나 휴진이면 같은 병원 의사가 사유를 적고 본인에게만 인계받을 수 있다")
    void colleagueTakesOverFromAnAbsentDoctor(String absence) throws Exception {
        // given
        Long third = staff("doctor-min", "DOCTOR");
        Long treatment = started();
        assertThat(change(owner, treatment, Map.of("comment", NOTE)).status()).isEqualTo(200);
        switch (absence) {
            case "계정 정지" -> jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", owner);
            case "이 병원에서만 정지" -> jdbc.update("DELETE FROM user_institution WHERE user_id = ?", owner);
            default -> jdbc.update("INSERT INTO recess (user_id, recess_start, recess_end, recess_reason, intt_cd) VALUES (?, ?, ?, '개인 사정', ?)",
                    owner, LocalDateTime.now().minusHours(1), LocalDateTime.now().plusHours(1), HOME);
        }

        // when
        Reply forThird = change(colleague, treatment, Map.of("doctorId", third, "handoverReason", "담당의 부재"));
        Reply withNote = change(colleague, treatment, Map.of("doctorId", colleague, "handoverReason", "담당의 부재", "comment", "덮어쓰기"));
        String before = state(treatment);
        Reply taken = change(colleague, treatment, Map.of("doctorId", colleague, "handoverReason", "담당의 부재"));
        String after = state(treatment);
        Reply finished = complete(colleague, treatment, "인계받아 진찰", revisionSeenBy(colleague, treatment));

        // then
        assertThat(List.of(forThird.status(), withNote.status())).containsOnly(403);
        assertThat(before).isEqualTo("IN_PROGRESS:" + owner + ":" + NOTE);
        assertThat(taken.status()).isEqualTo(200);
        assertThat(after).isEqualTo("IN_PROGRESS:" + colleague + ":" + NOTE);
        assertThat(finished.status()).isEqualTo(200);
    }

    @Test
    @DisplayName("진료를 취소하면 사유는 따로 남고 적어 둔 소견은 그대로 보인다")
    void cancelKeepsTheNote() throws Exception {
        // given
        Long treatment = started();
        assertThat(change(owner, treatment, Map.of("comment", NOTE)).status()).isEqualTo(200);

        // when
        Reply cancelled = send(owner, new Act("POST", "/api/treatment/" + treatment + "/cancel?cancelReason=patient-request", null));
        JsonNode shown = send(owner, new Act("GET", "/api/treatment/" + treatment, null)).body();

        // then
        assertThat(cancelled.status()).isEqualTo(200);
        assertThat(state(treatment)).isEqualTo("CANCELLED:" + owner + ":" + NOTE);
        assertThat(shown.path("treatmentComment").asText()).isEqualTo(NOTE);
        assertThat(shown.path("cancelReason").asText()).isEqualTo("patient-request");
    }

    @Test
    @DisplayName("취소 사유는 진료를 볼 수 있는 같은 병원 직원에게만 보이고 수정 번호는 의사에게만 보인다")
    void newFieldsStayInsideTheHospitalAndRole() throws Exception {
        // given
        Long treatment = started();
        assertThat(change(owner, treatment, Map.of("comment", NOTE)).status()).isEqualTo(200);
        assertThat(send(owner, new Act("POST", "/api/treatment/" + treatment + "/cancel?cancelReason=patient-request", null)).status()).isEqualTo(200);
        Map<String, Object> row = jdbc.queryForMap("SELECT p.patient_no, t.* FROM treatments t JOIN check_in c ON c.check_in_id = t.check_in_id JOIN patient p ON p.patient_no = c.patient_no "
                + "WHERE t.treatment_id = ?", treatment);
        String detail = "/api/treatment/" + treatment;
        List<String> lists = List.of("/api/treatment/patient/" + row.get("patient_no"), "/api/treatment/status/CANCELLED", "/api/treatment");
        List<String> all = new ArrayList<>(lists);
        all.addAll(List.of(detail, "/api/treatment/checkin/" + row.get("check_in_id")));
        Long pharmacist = staff("pharm-yun", "PHARMACIST");
        Long otherNurse = staffOf(OTHER, "nurse-other", "NURSE");
        List<Integer> usable = new ArrayList<>();
        for (Long outsider : List.of(stranger, otherNurse, pharmacist, records)) {
            usable.add(send(outsider, new Act("GET", "/api/work-sites", null)).status());
        }
        for (Long outsider : List.of(stranger, otherNurse)) {
            usable.add(send(outsider, new Act("GET", "/api/treatment", null)).status());
        }
        assertThat(usable).as("막히는 직원도 자기 병원에서는 정상으로 쓰는 계정").hasSize(6).containsOnly(200);
        for (String path : all) {
            assertThat(send(nurse, new Act("GET", path, null)).status()).as("같은 병원 간호사의 정상 조회 " + path).isEqualTo(200);
        }

        // when
        JsonNode byDoctor = send(owner, new Act("GET", detail, null)).body();
        List<JsonNode> byOthers = List.of(send(nurse, new Act("GET", detail, null)).body(), send(desk, new Act("GET", detail, null)).body());
        List<JsonNode> listed = new ArrayList<>();
        List<String> leaked = new ArrayList<>();
        List<Integer> forbidden = new ArrayList<>();
        for (String path : lists) {
            listed.add(send(nurse, new Act("GET", path, null)).body().path("content").path(0));
        }
        for (String path : all) {
            for (Long outsider : List.of(stranger, otherNurse, pharmacist, records)) {
                Reply reply = send(outsider, new Act("GET", path, null));
                String text = reply.body().toString();
                if (text.contains("patient-request") || text.contains(NOTE) || text.contains("cancelReason") || text.contains("revisionNo")) {
                    leaked.add(outsider + " " + path);
                }
                if (outsider.equals(pharmacist) || outsider.equals(records)) {
                    forbidden.add(reply.status());
                }
            }
        }
        List<Integer> hidden = List.of(send(stranger, new Act("GET", detail, null)).status(), send(otherNurse, new Act("GET", detail, null)).status());

        // then
        assertThat(byDoctor.path("revisionNo").isNumber()).isTrue();
        assertThat(byOthers).allSatisfy(shown -> {
            assertThat(shown.path("cancelReason").asText()).isEqualTo("patient-request");
            assertThat(shown.path("revisionNo").isNull()).isTrue();
        });
        assertThat(listed).allSatisfy(shown -> {
            assertThat(shown.path("cancelReason").asText()).isEqualTo("patient-request");
            assertThat(shown.has("revisionNo")).isFalse();
        });
        assertThat(leaked).isEmpty();
        assertThat(forbidden).hasSize(10).containsOnly(403);
        assertThat(hidden).containsOnly(404);
    }

    @Test
    @DisplayName("확정한 동의서의 문서에는 파일을 더하거나 폐기할 수 없고 정정본으로만 새 버전이 생긴다")
    void confirmedConsentFileIsClosed() throws Exception {
        // given
        Long consent = confirmed();
        Long document = jdbc.queryForObject("SELECT document_id FROM consent_instances WHERE consent_id = ?", Long.class, consent);
        List<String> stored = versions(document);

        // when
        Reply added = upload(records, document);
        Reply addedByDesk = upload(desk, document);
        Reply discarded = send(records, new Act("POST", "/api/documents/" + document + "/discard", Map.of("reason", "잘못 올림")));
        List<String> afterRequests = versions(document);
        Long correction = send(owner, new Act("POST", "/api/consents/" + consent + "/corrections", Map.of("reason", "오타")))
                .body().path("consentId").asLong();
        explain(correction, "고친 수술 목적");
        int signed = sign(correction, shown(correction)).status();
        int reconfirmed = send(owner, new Act("POST", "/api/consents/" + correction + "/confirm", null)).status();
        Reply addedAfterCorrection = upload(records, document);

        // then
        assertThat(stored).hasSize(1);
        assertThat(List.of(added.status(), addedByDesk.status(), discarded.status(), addedAfterCorrection.status())).containsOnly(400);
        assertThat(afterRequests).isEqualTo(stored);
        assertThat(List.of(signed, reconfirmed)).containsOnly(200);
        assertThat(versions(document)).hasSize(2).startsWith(stored.get(0));
        assertThat(jdbc.queryForList("SELECT CONCAT(status, ':', document_version) FROM consent_instances ORDER BY consent_id", String.class))
                .containsExactly("SUPERSEDED:1", "CONFIRMED:2");
    }

    @Test
    @DisplayName("FHIR 로는 확정한 동의서와 정정본으로 바뀐 옛 동의서만 나가고 상태와 대체 관계가 저장된 것과 같다")
    void fhirGivesOnlyConfirmedConsents() throws Exception {
        // given
        Long original = confirmed();
        Long correction = send(owner, new Act("POST", "/api/consents/" + original + "/corrections", Map.of("reason", "오타")))
                .body().path("consentId").asLong();
        explain(correction, "고친 수술 목적");
        List<Integer> whileCorrecting = List.of(send(records, new Act("GET", "/fhir/Consent/" + correction, null)).status(),
                send(records, new Act("GET", "/fhir/DocumentReference/" + correction, null)).status());
        String stillActive = send(records, new Act("GET", "/fhir/Consent/" + original, null)).body().path("status").asText();
        assertThat(sign(correction, shown(correction)).status()).isEqualTo(200);
        int whileSigned = send(records, new Act("GET", "/fhir/Consent/" + correction, null)).status();
        assertThat(send(owner, new Act("POST", "/api/consents/" + correction + "/confirm", null)).status()).isEqualTo(200);
        Long cancelled = send(owner, new Act("POST", "/api/consents/" + correction + "/corrections", Map.of("reason", "다시 확인")))
                .body().path("consentId").asLong();
        assertThat(send(owner, new Act("POST", "/api/consents/" + cancelled + "/cancellation", Map.of("reason", "정정하지 않음"))).status()).isEqualTo(200);
        Long issued = explained("아직 서명하지 않은 설명");
        Long document = jdbc.queryForObject("SELECT document_id FROM consent_instances WHERE consent_id = ?", Long.class, original);
        long last = jdbc.queryForObject("SELECT MAX(id) FROM audit_log", Long.class);

        // when
        JsonNode consents = send(records, new Act("GET", "/fhir/Consent?patient=Patient/" + patientNo, null)).body();
        JsonNode documents = send(records, new Act("GET", "/fhir/DocumentReference?subject=Patient/" + patientNo, null)).body();
        JsonNode before = send(owner, new Act("GET", "/fhir/DocumentReference/" + original, null)).body();
        JsonNode after = send(owner, new Act("GET", "/fhir/DocumentReference/" + correction, null)).body();
        List<String> reads = jdbc.queryForList("SELECT CONCAT_WS('|', user_id, entity_type, entity_id) FROM audit_log "
                + "WHERE id > ? AND action_type = 'READ' ORDER BY id", String.class, last);
        List<Integer> hidden = new ArrayList<>();
        for (Long closed : List.of(cancelled, issued)) {
            hidden.add(send(records, new Act("GET", "/fhir/Consent/" + closed, null)).status());
            hidden.add(send(records, new Act("GET", "/fhir/DocumentReference/" + closed, null)).status());
        }
        List<Integer> outside = List.of(send(stranger, new Act("GET", "/fhir/Consent/" + correction, null)).status(),
                send(stranger, new Act("GET", "/fhir/DocumentReference/" + correction, null)).status());
        JsonNode outsideList = send(stranger, new Act("GET", "/fhir/Consent?patient=Patient/" + patientNo, null)).body();
        List<Integer> denied = List.of(send(desk, new Act("GET", "/fhir/Consent/" + correction, null)).status(),
                send(desk, new Act("GET", "/fhir/DocumentReference?subject=Patient/" + patientNo, null)).status());
        int wrong = send(records, new Act("GET", "/fhir/Consent?patient=" + patientNo, null)).status();

        // then
        assertThat(whileCorrecting).containsOnly(404);
        assertThat(whileSigned).isEqualTo(404);
        assertThat(stillActive).isEqualTo("active");
        assertThat(states(consents)).containsExactly(original + ":inactive", correction + ":active");
        assertThat(states(documents)).containsExactly(original + ":superseded", correction + ":current");
        assertThat(before.path("masterIdentifier").path("value").asText()).isEqualTo(document + ".1");
        assertThat(after.path("masterIdentifier").path("value").asText()).isEqualTo(document + ".2");
        assertThat(before.has("relatesTo")).isFalse();
        assertThat(after.path("relatesTo").path(0).path("code").asText()).isEqualTo("replaces");
        assertThat(after.path("relatesTo").path(0).path("target").path("reference").asText()).isEqualTo("DocumentReference/" + original);
        assertThat(List.of(hash(before), hash(after))).containsExactlyElementsOf(versions(document).stream().map(row -> row.split(":")[1]).toList());
        assertThat(reads).containsExactly(records + "|CONSENT|fhir:Consent?patient:" + patientNo,
                records + "|CONSENT|fhir:DocumentReference?patient:" + patientNo,
                owner + "|CONSENT|fhir:DocumentReference/" + original, owner + "|CONSENT|fhir:DocumentReference/" + correction);
        assertThat(hidden).hasSize(4).containsOnly(404);
        assertThat(outside).containsOnly(404);
        assertThat(outsideList.path("total").asInt(-1)).isZero();
        assertThat(denied).containsOnly(403);
        assertThat(wrong).isEqualTo(400);
        for (JsonNode resource : List.of(consents, documents, before, after)) {
            assertThat(standardProblems(resource)).as("FHIR R4 표준 검증기가 찾은 잘못").isEmpty();
        }
    }

    @Test
    @DisplayName("동의서가 아닌 의료 문서에는 지금처럼 새 버전을 올리고 폐기할 수 있다")
    void ordinaryDocumentStillTakesVersions() throws Exception {
        // given
        Long document = raw(records, "/api/documents?patientNo=" + patientNo + "&documentType=REFERRAL").body().path("documentId").asLong();

        // when
        Reply added = upload(records, document);
        Reply discarded = send(records, new Act("POST", "/api/documents/" + document + "/discard", Map.of("reason", "잘못 올림")));

        // then
        assertThat(added.status()).isEqualTo(201);
        assertThat(versions(document)).hasSize(2);
        assertThat(discarded.status()).isBetween(200, 204);
    }

    @Test
    @DisplayName("보관 문서는 역할마다 할 수 있는 일이 다르고 고른 판의 원본이 그대로 내려오며 폐기한 뒤에는 누구도 받을 수 없다")
    void storedDocumentsFollowRolesAndVersions() throws Exception {
        // given
        Long pharmacist = staff("pharm-yun", "PHARMACIST");
        Long otherRecords = staffOf(OTHER, "records-other", "MEDICAL_RECORDS");
        String list = "/api/documents?patientNo=" + patientNo;
        Long document = raw(desk, list + "&documentType=REFERRAL").body().path("documentId").asLong();
        byte[] first = files.values().iterator().next();
        assertThat(upload(records, document).status()).isEqualTo(201);
        String one = "/api/documents/" + document;
        Act discard = new Act("POST", one + "/discard", Map.of("reason", "다른 환자의 문서"));

        // when
        List<Integer> readers = new ArrayList<>();
        for (Long reader : List.of(owner, nurse, records)) {
            readers.add(send(reader, new Act("GET", list, null)).status());
            readers.add(download(reader, one + "?version=1").statusCode());
        }
        HttpResponse<byte[]> old = download(owner, one + "?version=1&reason=" + java.net.URLEncoder.encode("진료 확인", StandardCharsets.UTF_8));
        HttpResponse<byte[]> latest = download(owner, one);
        List<Integer> denied = new ArrayList<>();
        for (Long blocked : List.of(desk, pharmacist)) {
            denied.add(send(blocked, new Act("GET", list, null)).status());
            denied.add(download(blocked, one).statusCode());
            denied.add(send(blocked, discard).status());
        }
        for (Long blocked : List.of(owner, nurse)) {
            denied.add(send(blocked, discard).status());
            denied.add(upload(blocked, document).status());
        }
        List<Integer> hidden = List.of(send(otherRecords, new Act("GET", list, null)).status(), download(otherRecords, one).statusCode(),
                send(otherRecords, discard).status(), download(owner, one + "?version=9").statusCode());
        int noReason = send(records, new Act("POST", one + "/discard", Map.of("reason", " "))).status();
        int shownBefore = send(records, new Act("GET", list, null)).body().path("content").size();
        int discarded = send(records, discard).status();
        int shownAfter = send(records, new Act("GET", list, null)).body().path("content").size();
        List<Integer> afterwards = List.of(download(records, one).statusCode(), download(owner, one + "?version=1").statusCode(),
                upload(records, document).status(), send(records, discard).status());

        // then
        assertThat(readers).containsOnly(200);
        assertThat(old.body()).isEqualTo(first);
        assertThat(old.headers().firstValue("Content-Disposition")).contains("attachment; filename=\"document-" + document + "-v1\"");
        assertThat(old.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
        assertThat(latest.headers().firstValue("Content-Disposition")).contains("attachment; filename=\"document-" + document + "-v2\"");
        assertThat(denied).containsOnly(403);
        assertThat(hidden).containsOnly(404);
        assertThat(noReason).isEqualTo(400);
        assertThat(List.of(shownBefore, discarded, shownAfter)).containsExactly(1, 204, 0);
        assertThat(afterwards).containsOnly(404);
        assertThat(versions(document)).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'DOCUMENT_DISCARD' AND user_id = ?", Integer.class, records)).isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"다른 설명", "Appendectomy"})
    @DisplayName("환자가 본 뒤 설명이 바뀌었으면 서명을 받지 않고 바뀐 설명을 다시 확인하면 받는다")
    void signatureFollowsWhatThePatientSaw(String rewritten) throws Exception {
        // given
        Long consent = explained("appendectomy");
        Object seen = shown(consent);
        explain(consent, rewritten);

        // when
        Reply refused = sign(consent, seen);
        String kept = consentState(consent);
        Reply accepted = sign(consent, shown(consent));

        // then
        assertThat(refused.status()).isEqualTo(409);
        assertThat(kept).isEqualTo("ISSUED:0");
        assertThat(accepted.status()).isEqualTo(200);
        assertThat(consentState(consent)).isEqualTo("SIGNED:1");
    }

    @Test
    @DisplayName("설명을 고치는 중에 온 서명은 기다렸다가 바뀐 것을 보고 거절된다")
    void signatureWaitsForARewrite() throws Exception {
        // given
        Long consent = explained("첫 설명");
        Object seen = shown(consent);
        AtomicReference<Reply> reply = new AtomicReference<>();

        // when
        whileOpen(() -> jdbc.update("UPDATE consent_instances SET explanation_json = REPLACE(explanation_json, '첫 설명', '고친 설명') "
                + "WHERE consent_id = ?", consent), () -> reply.set(quietly(nurse, signature(consent, seen))));

        // then
        assertThat(secondWaited).isTrue();
        assertThat(reply.get().status()).isEqualTo(409);
        assertThat(consentState(consent)).isEqualTo("ISSUED:0");
    }

    @Test
    @DisplayName("확인한 설명을 알려 주지 않거나 다른 동의서의 것을 보내면 서명을 받지 않는다")
    void signatureNeedsTheRightDocument() throws Exception {
        // given
        Long first = explained("같은 설명");
        Long second = explained("같은 설명");

        // when
        Reply missing = sign(first, null);
        Reply swapped = sign(first, shown(second));

        // then
        assertThat(missing.status()).isEqualTo(400);
        assertThat(swapped.status()).isEqualTo(409);
        assertThat(consentState(first)).isEqualTo("ISSUED:0");
    }

    @Test
    @DisplayName("다른 병원 의사와 직원은 진료와 동의서와 문서를 찾을 수 없고 아무것도 바뀌지 않는다")
    void anotherHospitalChangesNothing() throws Exception {
        // given
        Long treatment = started();
        Long consent = explained("수술 목적");
        Object seen = shown(consent);
        Long confirmed = confirmed();
        Long document = jdbc.queryForObject("SELECT document_id FROM consent_instances WHERE consent_id = ?", Long.class, confirmed);
        Long otherRecords = staffOf(OTHER, "records-other", "MEDICAL_RECORDS");
        List<Object> before = List.of(state(treatment), consentState(consent), versions(document));
        Object revision = revision(treatment);

        // when
        List<Integer> statuses = new ArrayList<>();
        statuses.add(complete(stranger, treatment, "남의 병원", revision).status());
        statuses.add(send(stranger, new Act("PUT", "/api/treatment/" + treatment, body("comment", "남의 병원", "revisionNo", revision))).status());
        statuses.add(send(stranger, new Act("PUT", "/api/treatment/" + treatment,
                body("doctorId", stranger, "handoverReason", "가져가기", "revisionNo", revision))).status());
        statuses.add(send(stranger, new Act("POST", "/api/treatment/" + treatment + "/cancel?cancelReason=x", null)).status());
        statuses.add(send(stranger, signature(consent, seen)).status());
        statuses.add(upload(otherRecords, document).status());

        // then
        assertThat(statuses).containsOnly(404);
        assertThat(List.of(state(treatment), consentState(consent), versions(document))).isEqualTo(before);
    }

    private Long started() {
        Long treatment = treatment(patient());
        treatmentService.startTreatment(treatment);
        return treatment;
    }

    private Object revision(Long treatment) throws Exception {
        return revisionSeenBy(owner, treatment);
    }

    private Object revisionSeenBy(Long reader, Long treatment) throws Exception {
        JsonNode revision = send(reader, new Act("GET", "/api/treatment/" + treatment, null)).body().path("revisionNo");
        return revision.isNumber() ? revision.asInt() : null;
    }

    private Reply change(Long userId, Long treatment, Map<String, Object> fields) throws Exception {
        Map<String, Object> body = new HashMap<>(fields);
        body.put("revisionNo", jdbc.queryForList("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                + "AND table_name = 'treatments' AND column_name = 'revision_no'", Integer.class).get(0) == 0 ? null
                : jdbc.queryForObject("SELECT revision_no FROM treatments WHERE treatment_id = ?", Integer.class, treatment));
        return send(userId, new Act("PUT", "/api/treatment/" + treatment, body));
    }

    private Reply complete(Long userId, Long treatment, String comment, Object revision) throws Exception {
        return send(userId, new Act("POST", "/api/treatment/" + treatment + "/complete", body("comment", comment, "revisionNo", revision)));
    }

    private String state(Long treatment) {
        return jdbc.queryForObject("SELECT CONCAT_WS(':', treatment_status, treatment_doc, COALESCE(treatment_comment, '없음')) "
                + "FROM treatments WHERE treatment_id = ?", String.class, treatment);
    }

    private Long explained(String purpose) throws Exception {
        Long consent = send(owner, new Act("POST", "/api/consents", Map.of("patientNo", patientNo, "templateCode", "SURGERY")))
                .body().path("consentId").asLong();
        explain(consent, purpose);
        return consent;
    }

    private void explain(Long consent, String purpose) throws Exception {
        assertThat(send(owner, new Act("PUT", "/api/consents/" + consent + "/explanation", Map.of("fields", Map.of("purpose", purpose),
                "staff", List.of(Map.of("name", "정해인", "role", "집도의", "specialist", true))))).status()).isEqualTo(200);
    }

    private Object shown(Long consent) throws Exception {
        JsonNode hash = send(nurse, new Act("GET", "/api/consents/" + consent, null)).body().path("contentSha256");
        return hash.isTextual() ? hash.asText() : null;
    }

    private Act signature(Long consent, Object seen) {
        return new Act("POST", "/api/consents/" + consent + "/signature", body("signerType", "SELF", "signerName", "남도현",
                "checks", Map.of("c1", true), "signaturePngBase64", png(), "contentSha256", seen));
    }

    private Reply sign(Long consent, Object seen) throws Exception {
        return send(nurse, signature(consent, seen));
    }

    private Long confirmed() throws Exception {
        Long consent = explained("수술 목적");
        assertThat(sign(consent, shown(consent)).status()).isEqualTo(200);
        assertThat(send(owner, new Act("POST", "/api/consents/" + consent + "/confirm", null)).status()).isEqualTo(200);
        return consent;
    }

    private static List<String> states(JsonNode bundle) {
        List<String> states = new ArrayList<>();
        bundle.path("entry").forEach(entry -> states.add(entry.path("resource").path("id").asText() + ":"
                + entry.path("resource").path("status").asText()));
        return states;
    }

    private static String hash(JsonNode document) {
        return document.path("content").path(0).path("attachment").path("extension").path(0).path("valueString").asText();
    }

    private static List<String> standardProblems(JsonNode resource) {
        ca.uhn.fhir.context.FhirContext context = ca.uhn.fhir.context.FhirContext.forR4Cached();
        var support = new org.hl7.fhir.common.hapi.validation.support.ValidationSupportChain(context.getValidationSupport(),
                new org.hl7.fhir.common.hapi.validation.support.InMemoryTerminologyServerValidationSupport(context),
                new org.hl7.fhir.common.hapi.validation.support.CommonCodeSystemsTerminologyService(context));
        return context.newValidator().registerValidatorModule(new org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator(support))
                .validateWithResult(resource.toString()).getMessages().stream()
                .filter(message -> message.getSeverity().ordinal() >= ca.uhn.fhir.validation.ResultSeverityEnum.ERROR.ordinal())
                .map(message -> message.getLocationString() + " " + message.getMessage()).distinct().toList();
    }

    private String consentState(Long consent) {
        return jdbc.queryForObject("SELECT CONCAT(c.status, ':', (SELECT COUNT(*) FROM consent_signatures s WHERE s.consent_id = c.consent_id)) "
                + "FROM consent_instances c WHERE c.consent_id = ?", String.class, consent);
    }

    private List<String> versions(Long document) {
        return jdbc.queryForList("SELECT CONCAT_WS(':', v.version_no, v.sha256, v.object_key) FROM document_versions v "
                + "WHERE v.document_id = ? ORDER BY v.version_no", String.class, document);
    }

    private Reply upload(Long userId, Long document) throws Exception {
        return raw(userId, "/api/documents/" + document + "/versions");
    }

    private HttpResponse<byte[]> download(Long userId, String path) throws Exception {
        return client.send(request(userId, path).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private Reply raw(Long userId, String path) throws Exception {
        return read(request(userId, path).header("Content-Type", "application/pdf")
                .POST(HttpRequest.BodyPublishers.ofByteArray("%PDF-1.7 다른 파일".getBytes(StandardCharsets.UTF_8))).build());
    }

    private Reply send(Long userId, Act act) throws Exception {
        HttpRequest.BodyPublisher body = act.body() == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(act.body()));
        return read(request(userId, act.path()).header("Content-Type", "application/json").method(act.method(), body).build());
    }

    private Reply quietly(Long userId, Act act) {
        try {
            return send(userId, act);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private Reply read(HttpRequest request) throws Exception {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(), response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body()));
    }

    private HttpRequest.Builder request(Long userId, String path) {
        String token = jdbc.queryForObject("SELECT id, role, intt_cd FROM `user` WHERE id = ?",
                (row, index) -> jwtUtil.generateAccessToken(row.getLong(1), row.getString(2), row.getString(3)).getValue(), userId);
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + token);
    }

    private Long staff(String loginId, String role) {
        return staffOf(HOME, loginId, role);
    }

    private Long staffOf(String institution, String loginId, String role) {
        jdbc.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, department_id) "
                + "SELECT ?, '서지안', 'unusable', ?, 'ACTIVE', ?, id FROM department WHERE department_code = 'INTERNAL'", loginId, role, institution);
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) SELECT u.id, i.institution_id, true "
                + "FROM `user` u JOIN institution i ON i.institution_code = ? WHERE u.login_id = ?", institution, loginId);
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> body = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    private static String png() {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), "png", out);
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
