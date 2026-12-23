package com.sleekydz86.fhir.hl7v2;

import org.junit.jupiter.api.AfterEach;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.core.audit.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(classes = Hl7v2InboundMySqlTest.Config.class)
@EnabledOnMySqlTarget
class Hl7v2InboundMySqlTest {

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("hl7_inbound")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
    }

    @Configuration
    @EnableAutoConfiguration
    @EntityScan("com.sleekydz86.fhir.hl7v2")
    @EnableJpaRepositories("com.sleekydz86.fhir.hl7v2")
    @Import(Hl7v2InboundService.class)
    static class Config {
    }

    @MockitoBean
    private AuditService auditService;

    @Autowired
    private Hl7v2InboundService service;

    @Autowired
    private Hl7InboundMessageRepository repository;

    private static void enterInstitution() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void leaveInstitution() {
        TenantContext.clear();
    }

    @BeforeEach
    void setUp() {
        enterInstitution();
        repository.deleteAll();
        reset(auditService);
    }

    private static String message(String controlId, String name) {
        return "MSH|^~\\&|LEGACY|OLD_HOSPITAL|R|F|20261216163005||ADT^A04|" + controlId
                + "|P|2.5.1\rPID|1||1001^^^X||" + name + "||19900102|M\r";
    }

    @Test
    @DisplayName("처음 받은 메시지는 AA로 응답하고 제어 번호와 해시만 기록하며 이름은 저장하지 않는다")
    void firstMessageIsAcceptedAndRecorded() {
        // given
        String raw = message("CTRL-1", "홍길동");

        // when
        String ack = service.receive(9L, raw);

        // then
        assertThat(ack).contains("MSA|AA|CTRL-1");
        List<Hl7InboundMessageEntity> rows = repository.findAll();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getControlId()).isEqualTo("CTRL-1");
        assertThat(rows.get(0).getPayloadSha256()).hasSize(64);
        assertThat(rows.get(0).getSendingApp()).isEqualTo("LEGACY");
        assertThat(rows.get(0).getAckMessage()).doesNotContain("홍길동");
        verify(auditService).logAuditRequired(eq(9L), eq("HL7_RECEIVE"), eq("HL7_INBOUND"), eq("CTRL-1"), any(),
                anyString(), any(), any());
    }

    @Test
    @DisplayName("같은 메시지가 다시 오면 처음 응답을 그대로 돌려주고 기록은 한 건이다")
    void duplicateReturnsFirstAck() {
        // given
        String raw = message("CTRL-2", "홍길동");
        String first = service.receive(9L, raw);

        // when
        String second = service.receive(9L, raw);

        // then
        assertThat(second).isEqualTo(first);
        assertThat(repository.count()).isEqualTo(1);
        verify(auditService, times(1)).logAuditRequired(anyLong(), anyString(), anyString(), anyString(), any(),
                any(), any(), any());
    }

    @Test
    @DisplayName("줄바꿈이나 MLLP 감싸기만 다르게 재전송해도 같은 메시지로 본다")
    void framingDifferencesAreTheSameMessage() {
        // given
        String raw = message("CTRL-3", "홍길동");
        String first = service.receive(9L, raw);

        // when
        String lf = service.receive(9L, raw.replace("\r", "\n"));
        String framed = service.receive(9L, "\u000B" + raw + "\u001C\r");

        // then
        assertThat(lf).isEqualTo(first);
        assertThat(framed).isEqualTo(first);
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("보낸 기관이 다르면 같은 제어 번호와 다른 내용이어도 각각 받아들인다")
    void sameControlIdFromDifferentSendersIsAccepted() {
        // given
        String fromA = "MSH|^~\\&|LEGACY|HOSPITAL_A|R|F|20261216163005||ADT^A04|1|P|2.5.1\rPID|1||1^^^X||가||19900102|M\r";
        String fromB = "MSH|^~\\&|LEGACY|HOSPITAL_B|R|F|20261216163005||ADT^A04|1|P|2.5.1\rPID|1||2^^^X||나||19900102|M\r";

        // when
        String ackA = service.receive(9L, fromA);
        String ackB = service.receive(9L, fromB);

        // then
        assertThat(ackA).contains("MSA|AA|1");
        assertThat(ackB).contains("MSA|AA|1");
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("제어 번호는 대소문자를 구분한다")
    void controlIdIsCaseSensitive() {
        // given
        service.receive(9L, message("ctrl-9", "홍길동"));

        // when
        String ack = service.receive(9L, message("CTRL-9", "김철수"));

        // then
        assertThat(ack).contains("MSA|AA|CTRL-9");
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("빈 줄이 더 붙은 재전송도 파서가 같게 읽으므로 같은 메시지로 본다")
    void extraBlankLinesAreTheSameMessage() {
        // given
        String raw = message("CTRL-10", "홍길동");
        String first = service.receive(9L, raw);

        // when
        String again = service.receive(9L, raw.replace("\r", "\r\r\n\n"));

        // then
        assertThat(again).isEqualTo(first);
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("보낸 시스템과 기관이 모두 비어 있어도 중복은 막히고 같은 내용은 재생된다")
    void anonymousSenderStillDeduplicates() {
        // given
        String raw = "MSH|^~\\&|||R|F|20261216163005||ADT^A04|ANON-1|P|2.5.1\rPID|1||1001^^^X||홍길동||19900102|M\r";
        String first = service.receive(9L, raw);

        // when
        String again = service.receive(9L, raw);
        String conflict = service.receive(9L, raw.replace("홍길동", "김철수"));

        // then
        assertThat(again).isEqualTo(first);
        assertThat(conflict).contains("DUPLICATE_ID_CONFLICT");
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 제어 번호에 다른 내용이 오면 충돌로 거절하고 원본 기록은 그대로다")
    void sameIdDifferentContentIsConflict() {
        // given
        service.receive(9L, message("CTRL-4", "홍길동"));
        String originalHash = repository.findBySendingAppAndSendingFacilityAndControlId("LEGACY", "OLD_HOSPITAL", "CTRL-4").orElseThrow().getPayloadSha256();

        // when
        String ack = service.receive(9L, message("CTRL-4", "김철수"));

        // then
        assertThat(ack).contains("MSA|AE|CTRL-4|MSH-10 DUPLICATE_ID_CONFLICT");
        assertThat(repository.count()).isEqualTo(1);
        assertThat(repository.findBySendingAppAndSendingFacilityAndControlId("LEGACY", "OLD_HOSPITAL", "CTRL-4").orElseThrow().getPayloadSha256()).isEqualTo(originalHash);
    }

    @Test
    @DisplayName("검증에 실패한 메시지는 기록하지 않아서 고친 내용을 같은 번호로 다시 보낼 수 있다")
    void rejectedMessageIsNotRecorded() {
        // given
        String broken = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|CTRL-5|P|2.5.1\rPID|1\r";

        // when
        String rejected = service.receive(9L, broken);
        String fixed = service.receive(9L, message("CTRL-5", "홍길동"));

        // then
        assertThat(rejected).contains("MSA|AE|CTRL-5");
        assertThat(fixed).contains("MSA|AA|CTRL-5");
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 메시지를 8개 스레드가 동시에 보내도 기록은 한 건이고 모두 같은 AA 응답을 받는다")
    void concurrentDuplicatesRecordOnce() throws Exception {
        // given
        String raw = message("CTRL-6", "홍길동");
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        // when
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                enterInstitution();
                try {
                    start.await();
                    return service.receive(9L, raw);
                } finally {
                    TenantContext.clear();
                }
            }));
        }
        start.countDown();
        Set<String> acks = new HashSet<>();
        for (Future<String> future : futures) {
            acks.add(future.get());
        }
        pool.shutdown();

        // then
        assertThat(repository.count()).isEqualTo(1);
        assertThat(acks).hasSize(1);
        assertThat(acks.iterator().next()).contains("MSA|AA|CTRL-6");
        verify(auditService, times(1)).logAuditRequired(anyLong(), anyString(), anyString(), anyString(), any(),
                any(), any(), any());
    }

    @Test
    @DisplayName("같은 번호에 다른 내용이 동시에 오면 하나만 기록되고 나머지는 충돌 응답을 받는다")
    void concurrentConflictingContentRecordsOnlyOne() throws Exception {
        // given
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        // when
        for (int i = 0; i < threads; i++) {
            String raw = message("CTRL-7", "환자" + i);
            futures.add(pool.submit(() -> {
                enterInstitution();
                try {
                    start.await();
                    return service.receive(9L, raw);
                } finally {
                    TenantContext.clear();
                }
            }));
        }
        start.countDown();
        int accepted = 0;
        int conflicts = 0;
        for (Future<String> future : futures) {
            String ack = future.get();
            if (ack.contains("MSA|AA|")) {
                accepted++;
            } else if (ack.contains("DUPLICATE_ID_CONFLICT")) {
                conflicts++;
            }
        }
        pool.shutdown();

        // then
        assertThat(repository.count()).isEqualTo(1);
        assertThat(accepted).isEqualTo(1);
        assertThat(conflicts).isEqualTo(threads - 1);
    }

    @Test
    @DisplayName("감사 기록이 실패하면 수신 기록도 남지 않고 예외가 나가며 다시 보내면 처리된다")
    void auditFailureRollsBackRecord() {
        // given
        String raw = message("CTRL-8", "홍길동");
        doThrow(new IllegalStateException("감사 저장 실패")).when(auditService)
                .logAuditRequired(anyLong(), anyString(), anyString(), anyString(), any(), any(), any(), any());

        // when
        assertThatThrownBy(() -> service.receive(9L, raw)).isInstanceOf(IllegalStateException.class);
        long afterFailure = repository.count();
        reset(auditService);
        String retried = service.receive(9L, raw);

        // then
        assertThat(afterFailure).isZero();
        assertThat(retried).contains("MSA|AA|CTRL-8");
        assertThat(repository.count()).isEqualTo(1);
    }
}
