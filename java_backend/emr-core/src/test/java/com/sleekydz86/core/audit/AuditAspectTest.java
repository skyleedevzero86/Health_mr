package com.sleekydz86.core.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.audit.aspect.AuditAspect;
import com.sleekydz86.core.audit.entity.AuditEntity;
import com.sleekydz86.core.audit.repository.AuditRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class AuditAspectTest {

    static class Work {
        final List<String> saved = new ArrayList<>();

        @AuditLog(action = AuditLog.ActionType.CREATE)
        public Map<String, Object> save(Map<String, Object> request) {
            saved.add("saved");
            return Map.of("id", 31, "status", "ACTIVE", "symptoms", "기침", "newPhoneColumn", "010-1111-2222");
        }

        @AuditLog(action = AuditLog.ActionType.UPDATE)
        public void refuse(Long id) {
            throw new BusinessException("010-3333-4444 번호는 이미 있습니다.");
        }

        @AuditLog(action = AuditLog.ActionType.UPDATE)
        public void breakDown(Long id) {
            throw new IllegalStateException("기침 환자 자료 오류");
        }

        @AuditLog(action = AuditLog.ActionType.UPDATE)
        public Object answerUnreadable() {
            return new Object() {
                public String getStatus() {
                    throw new IllegalStateException("기침 환자 자료 오류");
                }
            };
        }

        @AuditLog(action = AuditLog.ActionType.READ)
        public List<String> read(List<String> drugCodes) {
            return List.of("자료");
        }
    }

    private final AuditRepository repository = mock(AuditRepository.class);
    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final Work work = new Work();
    private Work audited;

    @BeforeEach
    void setUp() {
        ObjectMapper json = new ObjectMapper().findAndRegisterModules();
        ObjectProvider<MeterRegistry> registries = mock(ObjectProvider.class);
        when(registries.getIfAvailable(any())).thenReturn(registry);
        AuditService service = new AuditService(repository, json, mock(PlatformTransactionManager.class), registries);
        AspectJProxyFactory factory = new AspectJProxyFactory(work);
        factory.setProxyTargetClass(true);
        factory.addAspect(new AuditAspect(service, json));
        audited = factory.getProxy();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(7L, null, List.of()));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private double lost() {
        return registry.get("emr.audit.write.failures").counter().count();
    }

    private AuditEntity recorded() {
        ArgumentCaptor<AuditEntity> captor = ArgumentCaptor.forClass(AuditEntity.class);
        verify(repository, atLeastOnce()).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("감사 저장이 실패해도 저장한 결과를 그대로 돌려주고 유실 건수가 하나 늘며 실패 기록을 다시 남기지 않는다")
    void savedWorkIsAnsweredWhenAuditFails() {
        // given
        double before = lost();
        when(repository.save(any())).thenThrow(new DataIntegrityViolationException("too long"));

        // when
        Map<String, Object> answer = audited.save(Map.of("quantity", 2));

        // then
        assertThat(before).isZero();
        assertThat(answer).containsEntry("id", 31);
        assertThat(work.saved).hasSize(1);
        assertThat(lost()).isEqualTo(1);
        verify(repository).save(any());
    }

    @Test
    @DisplayName("남길 내용을 글자로 바꾸지 못하면 업무 결과는 그대로 주고 기록은 내용 없이 남기며 유실로 센다")
    void unreadableContentIsCountedAsLost() {
        // when
        Object answer = audited.answerUnreadable();

        // then
        assertThat(answer).isNotNull();
        assertThat(recorded().getAfterData()).isNull();
        assertThat(lost()).isEqualTo(1);
    }

    @Test
    @DisplayName("업무가 거절됐을 때 감사 저장까지 실패해도 원래 거절 까닭이 그대로 전해진다")
    void refusalIsNotReplacedByAuditFailure() {
        // given
        when(repository.save(any())).thenThrow(new DataIntegrityViolationException("too long"));

        // when
        Throwable thrown = catchThrowable(() -> audited.refuse(5L));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        assertThat(lost()).isEqualTo(1);
    }

    @Test
    @DisplayName("조회는 감사 기록을 남기지 못하면 지금처럼 자료를 주지 않는다")
    void readStillFailsWithoutAudit() {
        // given
        when(repository.save(any())).thenThrow(new DataIntegrityViolationException("too long"));

        // when
        Throwable thrown = catchThrowable(() -> audited.read(List.of("200000001")));

        // then
        assertThat(thrown).isInstanceOf(TransactionException.class);
        assertThat(lost()).isEqualTo(1);
    }

    @Test
    @DisplayName("처음 보는 이름의 글자 칸은 값 없이 이름만 남고 번호와 상태는 남는다")
    void unknownTextColumnsKeepOnlyTheirNames() {
        // given
        Map<String, Object> request = Map.of("quantity", 2, "memo", "통증 호소", "birthDate", List.of(1990, 1, 2));

        // when
        audited.save(request);

        // then
        AuditEntity entity = recorded();
        assertThat(entity.getEntityId()).isEqualTo("31");
        assertThat(entity.getBeforeData()).contains("\"quantity\":2", "\"omitted\":[\"birthDate\",\"memo\"]").doesNotContain("통증", "1990");
        assertThat(entity.getAfterData()).contains("\"status\":\"ACTIVE\"", "newPhoneColumn", "symptoms").doesNotContain("기침", "1111");
    }

    @Test
    @DisplayName("실패 까닭은 업무 안내 문구만 연락처를 가려 남기고 그 밖의 오류는 종류만 남긴다")
    void failureReasonDoesNotCarryPersonalData() {
        // given
        List<String> reasons = new ArrayList<>();

        // when
        catchThrowable(() -> audited.refuse(5L));
        reasons.add(recorded().getAfterData());
        catchThrowable(() -> audited.breakDown(5L));
        reasons.add(recorded().getAfterData());

        // then
        assertThat(reasons.get(0)).contains("번호는 이미 있습니다").doesNotContain("3333");
        assertThat(reasons.get(1)).contains("IllegalStateException").doesNotContain("기침");
    }
}
