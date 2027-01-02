package com.sleekydz86.emrclinical.prescription;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.prescription.api.AdministrativeActionApiClientImpl;
import com.sleekydz86.emrclinical.prescription.api.DrugInfoApiClientImpl;
import com.sleekydz86.emrclinical.prescription.api.PublicDrugApi;
import com.sleekydz86.emrclinical.prescription.api.dto.AdministrativeActionResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoItemResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoSearchRequest;
import com.sleekydz86.emrclinical.prescription.controller.PrescriptionController;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.prescription.service.DrugAdministrativeActionService;
import com.sleekydz86.emrclinical.prescription.service.DrugInfoService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionSafetyService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SuppressWarnings({"unchecked", "removal"})
class PublicDrugApiOutageTest {

    private record Answer(int status, String type, String body) {
    }

    private static final String INSIDE = "inside-detail-7731";
    private static final String DRUG = "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":["
            + "{\"itemSeq\":\"200000001\",\"itemName\":\"가약\",\"entpName\":\"한빛제약\"}]}}}";
    private static final String ACTION = "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":["
            + "{\"ITEM_SEQ\":\"200000001\",\"ITEM_NAME\":\"가약\",\"ADM_DISPS_NAME\":\"판매정지\",\"RLS_END_DATE\":\"29991231\"}]}}}";
    private static final String NOTHING = "{\"response\":{\"header\":{\"resultCode\":\"03\",\"resultMsg\":\"NODATA\"}}}";
    private static final String EMPTY = "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":[]}}}";

    private final Deque<Answer> answers = new ArrayDeque<>();
    private final List<String> asked = new ArrayList<>();
    private final Map<String, byte[]> cache = new HashMap<>();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private HttpServer server;
    private ExecutorService silence;
    private DrugInfoService drugs;
    private DrugAdministrativeActionService actions;

    @BeforeEach
    void open() throws Exception {
        WebClient client = answeringServer();
        logs.start();
        ((Logger) LoggerFactory.getLogger("com.sleekydz86")).addAppender(logs);
        DrugInfoApiClientImpl drugClient = new DrugInfoApiClientImpl(client);
        AdministrativeActionApiClientImpl actionClient = new AdministrativeActionApiClientImpl(client);
        for (Object target : List.of(drugClient, actionClient)) {
            ReflectionTestUtils.setField(target, "serviceKey", "key-for-check");
            ReflectionTestUtils.setField(target, "maxRetryAttempts", 2);
            ReflectionTestUtils.setField(target, "retryDelay", 5L);
        }
        drugs = new DrugInfoService(drugClient, redis());
        actions = new DrugAdministrativeActionService(actionClient, redis());
        for (Object target : List.of(drugs, actions)) {
            ReflectionTestUtils.setField(target, "cacheEnabled", true);
            ReflectionTestUtils.setField(target, "cacheTtl", 60L);
            ReflectionTestUtils.setField(target, "cachePrefix", "p:" + target.getClass().getSimpleName() + ":");
        }
    }

    private WebClient answeringServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            asked.add(exchange.getRequestURI().getRawQuery());
            Answer answer = answers.size() > 1 ? answers.poll() : answers.peek();
            byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", answer.type());
            exchange.sendResponseHeaders(answer.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return WebClient.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void close() {
        ((Logger) LoggerFactory.getLogger("com.sleekydz86")).detachAppender(logs);
        server.stop(0);
        if (silence != null) {
            silence.shutdownNow();
        }
    }

    private RedisTemplate<String, Object> redis() {
        GenericJackson2JsonRedisSerializer json = new GenericJackson2JsonRedisSerializer();
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenAnswer(call -> json.deserialize(cache.get(call.<String>getArgument(0))));
        doAnswer(call -> cache.put(call.getArgument(0), json.serialize(call.getArgument(1)))).when(values).set(anyString(), any(), any(java.time.Duration.class));
        doAnswer(call -> cache.put(call.getArgument(0), json.serialize(call.getArgument(1)))).when(values).set(anyString(), any(), anyLong(), any());
        return redis;
    }

    private void answer(int status, String body) {
        answers.add(new Answer(status, "application/json", body));
    }

    private Object look(String target) {
        return target.equals("약품") ? drugs.getDrugInfoByItemSeq("200000001") : actions.findAdministrativeAction("200000001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"약품", "행정처분"})
    @DisplayName("서버 오류가 잠깐 나면 다시 물어 결과를 받고 한 번 받은 결과는 다시 묻지 않는다")
    void retriesShortOutage(String target) {
        // given
        answer(500, INSIDE);
        answer(503, INSIDE);
        answer(200, target.equals("약품") ? DRUG : ACTION);

        // when
        Object first = look(target);
        Object again = look(target);

        // then
        assertThat(asked).hasSize(3);
        for (Object found : List.of(first, again)) {
            String name = found instanceof DrugInfoItemResponse drug ? drug.getItemName()
                    : ((AdministrativeActionResponse) found).getItems().get(0).getItemName();
            assertThat(name).isEqualTo("가약");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"a+b/c==", "a%2Bb%2Fc%3D%3D"})
    @DisplayName("서비스 키는 어느 모양으로 적어 두어도 한 번만 바꿔 보내고 검색어의 특수문자도 그대로 전해진다")
    void keyAndWordsArriveIntact(String configured) {
        // given
        answer(200, EMPTY);
        for (Object service : List.of(drugs, actions)) {
            Object client = ReflectionTestUtils.getField(service, "apiClient");
            ReflectionTestUtils.setField(client, "serviceKey", configured);
        }

        // when
        drugs.searchDrugInfo(DrugInfoSearchRequest.builder().itemName("{가약} 5+1&2%").build());
        actions.findAdministrativeAction("200000001");

        // then
        assertThat(asked).hasSize(2).allSatisfy(query -> assertThat(query).contains("serviceKey=a%2Bb%2Fc%3D%3D&"));
        assertThat(java.util.Arrays.stream(asked.get(0).split("&")).filter(part -> part.startsWith("itemName="))
                .map(part -> java.net.URLDecoder.decode(part.substring(9), StandardCharsets.UTF_8))).containsExactly("{가약} 5+1&2%");
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"약품,500,3", "약품,401,1", "약품,404,1", "행정처분,500,3", "행정처분,429,1"})
    @DisplayName("바깥 서비스가 오류를 답하면 결과 없음이 아니라 연결 실패로 알리고 바깥의 답은 문구와 로그에 남기지 않는다")
    void outageIsNotAnEmptyResult(String target, int status, int calls) {
        // given
        answer(status, "{\"message\":\"" + INSIDE + "\"}");

        // when
        Throwable error = catchThrowable(() -> look(target));

        // then
        assertThat(error).isInstanceOf(BaseException.class);
        assertThat(((BaseException) error).getHttpStatus()).isEqualTo(503);
        assertThat(((BaseException) error).getErrorCode().name()).isEqualTo("DRUG_API_UNAVAILABLE");
        assertThat(error.getMessage()).doesNotContain(INSIDE);
        assertThat(asked).hasSize(calls);
        assertThat(logs.list).isNotEmpty().allSatisfy(event -> assertThat(event.getFormattedMessage()
                + (event.getThrowableProxy() == null ? "" : event.getThrowableProxy().getMessage())).doesNotContain(INSIDE, "key-for-check"));
        assertThat(cache).isEmpty();
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource(delimiter = '|', value = {
            "약품|{}", "약품|{\"response\":{\"header\":{\"resultCode\":\"22\",\"resultMsg\":\"LIMITED\"}}}", "약품|<OpenAPI_ServiceResponse/>",
            "행정처분|{}", "행정처분|{\"response\":{\"header\":{\"resultCode\":\"30\",\"resultMsg\":\"KEY\"}}}", "행정처분|<OpenAPI_ServiceResponse/>"})
    @DisplayName("200 이라도 오류 코드나 알 수 없는 답이면 결과 없음으로 보지 않는다")
    void strangeAnswerIsNotAnEmptyResult(String target, String body) {
        // given
        answers.add(new Answer(200, body.startsWith("<") ? "text/xml" : "application/json", body));

        // when
        Throwable error = catchThrowable(() -> look(target));

        // then
        assertThat(error).isInstanceOf(BaseException.class);
        assertThat(((BaseException) error).getErrorCode().name()).isEqualTo("DRUG_API_UNAVAILABLE");
    }

    @ParameterizedTest
    @ValueSource(strings = {NOTHING, EMPTY, "{\"header\":{\"resultCode\":\"03\"}}", "{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":[]}}"})
    @DisplayName("정상으로 답했는데 찾은 것이 없으면 오류 없이 빈 결과이고 처분도 없는 것으로 본다")
    void nothingFoundIsNormal(String body) {
        // given
        answer(200, body);

        // when
        DrugInfoItemResponse drug = drugs.getDrugInfoByItemSeq("200000009");
        List<DrugInfoItemResponse> list = drugs.searchDrugInfo(DrugInfoSearchRequest.builder().itemName("없는약").build());
        boolean active = actions.hasActiveAction("200000009");
        Map<String, Object> alone = new com.sleekydz86.emrclinical.prescription.api.controller.DrugAdministrativeActionController(actions)
                .checkActiveAction("200000009").getBody();
        assertThat(alone).containsEntry("status", "CHECKED").containsEntry("hasActiveAction", false).containsEntry("message", "유효한 행정처분이 없습니다");

        // then
        assertThat(drug).isNull();
        assertThat(list).isEmpty();
        assertThat(active).isFalse();
        assertThat(cache.keySet()).noneMatch(key -> key.contains("없는약"));
    }

    @Test
    @DisplayName("행정처분을 확인하지 못하면 처분이 없다고 답하지 않고 처방 등록용 확인만 모름으로 넘긴다")
    void unknownIsNotSafe() {
        // given
        answer(500, INSIDE);

        // when
        Throwable check = catchThrowable(() -> actions.hasActiveAction("200000001"));
        AdministrativeActionResponse duringPrescription = actions.checkAdministrativeAction("200000001");

        // then
        assertThat(check).isInstanceOf(BaseException.class);
        assertThat(((BaseException) check).getErrorCode().name()).isEqualTo("DRUG_API_UNAVAILABLE");
        assertThat(duringPrescription).isNull();
    }

    @Test
    @DisplayName("방금 실패한 서비스에는 약마다 다시 묻기를 되풀이하지 않고 살아나면 바로 쓴다")
    void doesNotWaitForEveryDrug() {
        // given
        answer(500, INSIDE);

        // when
        for (int i = 1; i <= 5; i++) {
            String code = "20000000" + i;
            catchThrowable(() -> drugs.getDrugInfoByItemSeq(code));
        }
        int whileDown = asked.size();
        answers.clear();
        answer(200, DRUG);
        DrugInfoItemResponse back = drugs.getDrugInfoByItemSeq("200000001");

        // then
        assertThat(whileDown).isEqualTo(3 + 4);
        assertThat(back.getItemName()).isEqualTo("가약");
    }

    private void silentServer() throws Exception {
        server.stop(0);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        silence = Executors.newCachedThreadPool();
        server.setExecutor(silence);
        server.createContext("/", exchange -> {
            synchronized (asked) {
                asked.add(exchange.getRequestURI().getRawQuery());
            }
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.start();
        WebClient client = WebClient.create("http://127.0.0.1:" + server.getAddress().getPort());
        useServer(client);
    }

    private void useServer(WebClient client) {
        ReflectionTestUtils.setField(ReflectionTestUtils.getField(drugs, "apiClient"), "drugInfoWebClient", client);
        ReflectionTestUtils.setField(ReflectionTestUtils.getField(actions, "apiClient"), "administrativeActionWebClient", client);
    }

    private MockMvc prescriptions() {
        TreatmentService treatments = mock(TreatmentService.class);
        PatientService patients = mock(PatientService.class);
        UserService users = mock(UserService.class);
        PrescriptionRepository repository = mock(PrescriptionRepository.class);
        TreatmentEntity treatment = mock(TreatmentEntity.class);
        when(treatment.getTreatmentId()).thenReturn(1L);
        when(treatments.getTreatmentById(1L)).thenReturn(treatment);
        when(treatments.findStoredPatientNo(1L)).thenReturn(10L);
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientNoValue()).thenReturn(10L);
        when(patients.getPatientInInstitution(10L)).thenReturn(patient);
        UserEntity doctor = mock(UserEntity.class);
        when(doctor.getRole()).thenReturn(RoleType.DOCTOR);
        when(doctor.getAccountStatus()).thenReturn(AccountStatus.ACTIVE);
        when(users.getUserInInstitution(5L)).thenReturn(doctor);
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        PrescriptionService service = new PrescriptionService(repository, treatments, patients, users, drugs, actions,
                mock(AuditService.class), mock(PlatformTransactionManager.class));
        ReflectionTestUtils.setField(service, "drugValidationEnabled", true);
        ReflectionTestUtils.setField(service, "checkAdministrativeActionOnPrescription", true);
        PrescriptionSafetyService safety = new PrescriptionSafetyService(drugs, null, null);
        ReflectionTestUtils.setField(safety, "drugValidationEnabled", true);
        return MockMvcBuilders.standaloneSetup(new PrescriptionController(service, null, null, safety)).build();
    }

    private String fiveDrugs() {
        String item = "{\"drugCode\":\"20000000%d\",\"drugName\":\"가약%d\",\"dosage\":\"식후\",\"dose\":\"1\",\"frequency\":3,\"days\":3,\"totalQuantity\":9,\"unit\":\"정\"}";
        return "{\"treatmentId\":1,\"patientNo\":10,\"prescriptionDocId\":5,\"prescriptionType\":\"OUTPATIENT\",\"prescriptionItems\":["
                + IntStream.rangeClosed(1, 5).mapToObj(i -> item.formatted(i, i)).collect(Collectors.joining(",")) + "]}";
    }

    @Test
    @DisplayName("약품 서버 두 곳이 답하지 않아도 약 다섯 개 처방은 11초 안에 저장되고 확인 불가로 알리며 두 번 이어서 답이 없으면 그다음 처방은 기다리지 않는다")
    void silentServersDoNotHoldPrescription() throws Exception {
        // given
        silentServer();
        MockMvc api = prescriptions();

        // when
        long started = System.nanoTime();
        MvcResult first = api.perform(post("/api/prescription/register").contentType(MediaType.APPLICATION_JSON).content(fiveDrugs())).andReturn();
        long firstMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        int askedByFirst = asked.size();
        started = System.nanoTime();
        MvcResult second = api.perform(post("/api/prescription/register").contentType(MediaType.APPLICATION_JSON).content(fiveDrugs())).andReturn();
        long secondMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        started = System.nanoTime();
        MvcResult third = api.perform(post("/api/prescription/register").contentType(MediaType.APPLICATION_JSON).content(fiveDrugs())).andReturn();
        long thirdMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        // then
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(201);
        assertThat(first.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("UNAVAILABLE");
        assertThat(firstMillis).isLessThan(11_000);
        assertThat(secondMillis).isLessThan(11_000);
        assertThat(third.getResponse().getStatus()).isEqualTo(201);
        assertThat(third.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("UNAVAILABLE");
        assertThat(thirdMillis).isLessThan(1_000);
        assertThat(askedByFirst).isEqualTo(2);
        assertThat(asked).hasSize(4);
    }

    private MvcResult registerOne() throws Exception {
        String one = fiveDrugs().replaceAll("(\\[\\{.*?\\}),.*\\]", "$1]");
        return prescriptions().perform(post("/api/prescription/register").contentType(MediaType.APPLICATION_JSON).content(one)).andReturn();
    }

    @ParameterizedTest
    @ValueSource(strings = {"없음", "있음", "실패"})
    @DisplayName("처방 등록은 행정처분이 없는 것과 있는 것과 확인하지 못한 것을 나누어 답한다")
    void administrativeActionResultIsToldApart(String kind) throws Exception {
        // given
        answer(200, DRUG);
        answer(kind.equals("실패") ? 500 : 200, kind.equals("있음") ? ACTION : NOTHING);

        // when
        MvcResult saved = registerOne();

        // then
        assertThat(saved.getResponse().getStatus()).isEqualTo(201);
        com.fasterxml.jackson.databind.JsonNode check = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(saved.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("safetyCheck").path("administrativeAction");
        assertThat(check.path("status").asText()).isEqualTo(kind.equals("실패") ? "UNAVAILABLE" : "CHECKED");
        assertThat(check.path("notices")).hasSize(kind.equals("있음") ? 1 : 0);
        assertThat(check.path("unverifiedDrugCodes").toString()).isEqualTo(kind.equals("실패") ? "[\"200000001\"]" : "[]");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "종료일이 비어 있음|{\"ADM_DISPS_NAME\":\"판매정지\"}|1|0",
            "종료일을 읽을 수 없음|{\"ADM_DISPS_NAME\":\"판매정지\",\"RLS_END_DATE\":\"2999-12-31\"}|1|0",
            "받지 못한 처분이 더 있음|{\"ADM_DISPS_NAME\":\"경고\",\"RLS_END_DATE\":\"20200101\"}|11|0",
            "끝난 처분 뒤에 적용 중인 처분과 받지 못한 처분이 있음|{\"ADM_DISPS_NAME\":\"경고\",\"RLS_END_DATE\":\"20200101\"},{\"ADM_DISPS_NAME\":\"판매정지\",\"RLS_END_DATE\":\"29991231\"}|11|1"})
    @DisplayName("처분이 지금 적용되는지 가릴 수 없으면 처분이 없다고 하지 않고 확인하지 못한 약으로 답하며 안내에는 적용 중인 처분만 적는다")
    void unreadableActionIsNotReportedAsNone(String kind, String items, int total, int notices) throws Exception {
        // given
        answer(200, DRUG);
        answer(200, "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"totalCount\":" + total + ",\"items\":[" + items + "]}}}");

        // when
        com.fasterxml.jackson.databind.JsonNode check = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(registerOne().getResponse().getContentAsString(StandardCharsets.UTF_8)).path("safetyCheck").path("administrativeAction");
        Map<String, Object> alone = new com.sleekydz86.emrclinical.prescription.api.controller.DrugAdministrativeActionController(actions)
                .checkActiveAction("200000001").getBody();

        // then
        assertThat(check.path("status").asText()).isEqualTo("UNAVAILABLE");
        assertThat(alone).containsEntry("status", "UNAVAILABLE").containsEntry("hasActiveAction", notices > 0)
                .doesNotContainValue("유효한 행정처분이 없습니다");
        assertThat(check.path("unverifiedDrugCodes").toString()).isEqualTo("[\"200000001\"]");
        assertThat(check.path("notices")).hasSize(notices).allSatisfy(notice -> assertThat(notice.asText()).contains("판매정지"));
    }

    @Test
    @DisplayName("답하지 않던 서비스도 쉬는 시간이 지나면 다시 물어 결과를 받는다")
    void silentServiceIsAskedAgainLater() throws Exception {
        // given
        silentServer();
        Throwable silent = catchThrowable(() -> PublicDrugApi.within(Duration.ofMillis(400), () -> drugs.getDrugInfoByItemSeq("200000001")));
        Throwable again = catchThrowable(() -> PublicDrugApi.within(Duration.ofMillis(400), () -> drugs.getDrugInfoByItemSeq("200000001")));
        Throwable resting = catchThrowable(() -> drugs.getDrugInfoByItemSeq("200000001"));
        int whileSilent = asked.size();
        Object publicApi = ReflectionTestUtils.getField(ReflectionTestUtils.getField(drugs, "apiClient"), "publicApi");
        CircuitBreaker breaker = (CircuitBreaker) ReflectionTestUtils.getField(publicApi, "silence");
        CircuitBreaker.State whileDown = breaker.getState();
        server.stop(0);
        answer(200, DRUG);
        useServer(answeringServer());
        breaker.transitionToHalfOpenState();

        // when
        DrugInfoItemResponse back = drugs.getDrugInfoByItemSeq("200000001");

        // then
        assertThat(silent).isInstanceOf(BaseException.class);
        assertThat(resting).isInstanceOf(BaseException.class);
        assertThat(again).isInstanceOf(BaseException.class);
        assertThat(whileSilent).isEqualTo(2);
        assertThat(whileDown).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(back.getItemName()).isEqualTo("가약");
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("업체나 건수가 다른 검색은 앞선 검색의 결과를 돌려받지 않는다")
    void searchesAreKeptApart() {
        // given
        answer(200, DRUG);
        answer(200, DRUG.replace("한빛제약", "새봄제약"));
        answer(200, EMPTY);

        // when
        List<String> makers = new ArrayList<>();
        for (DrugInfoSearchRequest request : List.of(
                DrugInfoSearchRequest.builder().itemName("가약").entpName("한빛제약").pageNo(1).numOfRows(10).build(),
                DrugInfoSearchRequest.builder().itemName("가약").entpName("새봄제약").pageNo(1).numOfRows(10).build(),
                DrugInfoSearchRequest.builder().itemName("가약").entpName("한빛제약").pageNo(1).numOfRows(10).build())) {
            makers.add(drugs.searchDrugInfo(request).get(0).getEntpName());
        }

        // then
        assertThat(makers).containsExactly("한빛제약", "새봄제약", "한빛제약");
        assertThat(asked).hasSize(2);
    }
}
