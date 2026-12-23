package com.sleekydz86.core.ai.ops;

import org.junit.jupiter.api.AfterEach;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.ai.AiGateway;
import com.sleekydz86.core.ai.AiPromptMasker;
import com.sleekydz86.core.ai.job.AiJobRunService;
import com.sleekydz86.core.ai.job.AiReviewItemService;
import com.sleekydz86.core.ai.store.JdbcAiBudgetLedger;
import com.sleekydz86.core.ai.store.JdbcAiControlGate;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiOpsAdminServiceTest {

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("스위치 범위는 전체와 정해진 작업과 제공사 이름만 받는다")
    void scopeIsValidated() {
        // given
        // when
        // then
        assertThatCode(() -> AiOpsAdminService.validateScope("GLOBAL")).doesNotThrowAnyException();
        assertThatCode(() -> AiOpsAdminService.validateScope("TASK:HEALTH_PROBE")).doesNotThrowAnyException();
        assertThatCode(() -> AiOpsAdminService.validateScope("PROVIDER:OPENAI")).doesNotThrowAnyException();
        assertThatThrownBy(() -> AiOpsAdminService.validateScope("TASK:DROP_TABLE"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> AiOpsAdminService.validateScope("PROVIDER:"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> AiOpsAdminService.validateScope("global"))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    @DisplayName("스위치 변경과 검토 판단은 호출자 트랜잭션에 합류하는 감사 저장만 쓰고 별도 트랜잭션 감사는 쓰지 않는다")
    void adminChangesUseRequiredAuditOnly() {
        // given
        JdbcAiControlGate controlGate = mock(JdbcAiControlGate.class);
        AiReviewItemService reviewItemService = mock(AiReviewItemService.class);
        AuditService auditService = mock(AuditService.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback<?>) invocation.getArgument(0)).doInTransaction(null));
        when(controlGate.find(anyString())).thenReturn(Map.of("scope_key", "GLOBAL"));
        when(reviewItemService.find(anyString(), anyLong())).thenReturn(Map.of("item_id", 1L));
        when(reviewItemService.decide(anyLong(), org.mockito.ArgumentMatchers.anyBoolean(), any(), any()))
                .thenReturn(true);
        AiOpsAdminService service = new AiOpsAdminService(mock(AiGateway.class), controlGate,
                mock(JdbcAiBudgetLedger.class), mock(AiJobRunService.class), reviewItemService,
                mock(AiOpsScheduler.class), auditService, new AiPromptMasker(), mock(JdbcTemplate.class),
                transactionTemplate);

        TenantContext.setAdmin(true);
        TenantContext.setTenantId("T001");

        // when
        service.updateControl(7L, new AiControlUpdateRequest("GLOBAL", false, "점검"), "127.0.0.1", "test");
        service.decideReviewItem(7L, 1L, new AiReviewDecisionRequest(true, "확인"), "127.0.0.1", "test");

        // then
        verify(auditService).logAuditRequired(any(), org.mockito.ArgumentMatchers.eq("AI_CONTROL_UPDATE"), any(),
                any(), any(), any(), any(), any());
        verify(auditService).logAuditRequired(any(), org.mockito.ArgumentMatchers.eq("AI_REVIEW_APPROVE"), any(),
                any(), any(), any(), any(), any());
        verifyNoMoreInteractions(auditService);
        verify(auditService, never()).logAudit(any(), any(), any(), any(), any(), any(), any(), any());
    }
}
