package com.sleekydz86.app.flow;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.emrclinical.treatment.controller.TreatmentController;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentUpdateRequest;
import com.sleekydz86.finance.contract.dto.ContractRequest;
import com.sleekydz86.finance.contract.dto.ContractResponse;
import com.sleekydz86.finance.contract.service.ContractService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledOnMySqlTarget
class AuditRecordMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String PHONE = "010-7788-1234";
    private static final String MAIL = "manager@partner.example";
    private static final String MANAGER = "서지안";

    @Autowired
    private ContractService contracts;
    @Autowired
    private TreatmentController treatments;
    @Autowired
    private jakarta.persistence.EntityManagerFactory factory;

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private MockHttpServletRequest browser;

    @BeforeEach
    void signIn() {
        browser = new MockHttpServletRequest();
        browser.addHeader("User-Agent", "emr-web");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(browser));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(doctor(), null,
                List.of(new SimpleGrantedAuthority("ROLE_DOCTOR"))));
        logs.start();
        ((Logger) LoggerFactory.getLogger("com.sleekydz86.core.audit")).addAppender(logs);
    }

    @AfterEach
    void signOut() {
        ((Logger) LoggerFactory.getLogger("com.sleekydz86.core.audit")).detachAppender(logs);
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    private static ContractRequest contract(long code) {
        return new ContractRequest(code, "한빛상사", "협력사", PHONE, 10L, MANAGER, PHONE, MAIL);
    }

    private long savedContracts(long code) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM contract WHERE contract_code = ?", Long.class, code);
    }

    private List<Map<String, Object>> records(String type) {
        return jdbc.queryForList("SELECT action_type, outcome, before_data, after_data, user_agent FROM audit_log WHERE entity_type = ? ORDER BY id", type);
    }

    @Test
    @DisplayName("브라우저 정보가 500자를 넘어도 저장한 계약처를 저장됐다고 답하고 감사 기록도 남는다")
    void longBrowserNameDoesNotTurnSavedWorkIntoFailure() {
        // given
        browser.removeHeader("User-Agent");
        browser.addHeader("User-Agent", "a".repeat(700));

        // when
        ContractResponse[] answered = new ContractResponse[1];
        Throwable thrown = catchThrowable(() -> answered[0] = contracts.createContract(contract(7001)));

        // then
        assertThat(savedContracts(7001)).isEqualTo(1);
        assertThat(thrown).isNull();
        assertThat(answered[0].getContractCode()).isEqualTo(7001);
        assertThat(records("ContractService")).singleElement().satisfies(row -> {
            assertThat(row.get("outcome")).isEqualTo("SUCCESS");
            assertThat(String.valueOf(row.get("user_agent"))).hasSize(500);
        });
    }

    @Test
    @DisplayName("감사 표에 쓸 수 없어도 저장은 성공으로 거절은 원래 까닭으로 답하고 유실을 로그로 알 수 있다")
    void unavailableAuditTableKeepsOutcomeAndReportsLoss() {
        // given
        jdbc.execute("RENAME TABLE audit_log TO audit_log_away");
        Throwable saved;
        Throwable refused;

        // when
        try {
            saved = catchThrowable(() -> contracts.createContract(contract(7002)));
            refused = catchThrowable(() -> contracts.createContract(contract(7002)));
        } finally {
            jdbc.execute("RENAME TABLE audit_log_away TO audit_log");
        }

        // then
        assertThat(savedContracts(7002)).isEqualTo(1);
        assertThat(saved).isNull();
        assertThat(refused).isInstanceOf(BaseException.class).hasMessageContaining("이미 존재하는 계약처 코드");
        assertThat(logs.list.stream().map(ILoggingEvent::getFormattedMessage).filter(line -> line.startsWith("감사 기록 유실"))).hasSize(2)
                .allSatisfy(line -> assertThat(line).contains("CREATE", "ContractService").doesNotContain(PHONE, MAIL, MANAGER));
        assertThat(logs.list).allSatisfy(event -> assertThat(event.getThrowableProxy()).isNull());
    }

    @Test
    @DisplayName("계약 담당자 이름과 연락처는 감사 표에 남지 않고 빠진 칸의 이름과 바뀐 업무 값은 남는다")
    void contractContactsAreNotRecorded() {
        // given
        ContractRequest request = contract(7003);

        // when
        contracts.createContract(request);
        catchThrowable(() -> contracts.createContract(request));

        // then
        List<Map<String, Object>> rows = records("ContractService");
        assertThat(rows).extracting(row -> row.get("outcome")).containsExactly("SUCCESS", "FAIL");
        assertThat(rows.toString()).doesNotContain(PHONE, PHONE.replace("-", ""), MAIL, MANAGER)
                .contains("한빛상사", "\"contractDiscount\":10", "contractManagerTel");
    }

    private void asRequest(Runnable work) {
        try (jakarta.persistence.EntityManager session = factory.createEntityManager()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.bindResource(factory,
                    new org.springframework.orm.jpa.EntityManagerHolder(session));
            try {
                work.run();
            } finally {
                org.springframework.transaction.support.TransactionSynchronizationManager.unbindResource(factory);
            }
        }
    }

    @Test
    @DisplayName("진료 소견과 취소 사유와 환자 이름은 감사 표에 남지 않고 진료 번호와 상태는 남는다")
    void clinicalTextIsNotRecorded() {
        // given
        Long treatmentId = treatment(patient());
        TreatmentUpdateRequest request = new TreatmentUpdateRequest();
        request.setComment("사흘째 심한 기침과 발열");
        request.setRevisionNo(0);

        // when
        asRequest(() -> treatments.updateTreatment(treatmentId, doctor(), request));
        asRequest(() -> treatments.cancelTreatment(treatmentId, doctor(), "우울감으로 귀가 희망"));

        // then
        List<Map<String, Object>> rows = records("TreatmentController");
        assertThat(rows).extracting(row -> row.get("action_type")).containsExactly("UPDATE", "DELETE");
        assertThat(rows.toString()).doesNotContain("기침", "우울감", "남도현", "정해인")
                .contains("\"treatmentId\":" + treatmentId, "treatmentStatus", "treatmentComment");
    }
}
