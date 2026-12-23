package com.sleekydz86.core.ai.ops;

import com.sleekydz86.core.operation.ExternalServiceStatusReader;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.ai.AiGateway;
import com.sleekydz86.core.ai.AiPromptMasker;
import com.sleekydz86.core.ai.AiProvider;
import com.sleekydz86.core.ai.AiTask;
import com.sleekydz86.core.ai.job.AiJobRunService;
import com.sleekydz86.core.ai.job.AiReviewItemService;
import com.sleekydz86.core.ai.store.JdbcAiBudgetLedger;
import com.sleekydz86.core.ai.store.JdbcAiControlGate;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AiOpsAdminService implements ExternalServiceStatusReader {

    private final AiGateway gateway;
    private final JdbcAiControlGate controlGate;
    private final JdbcAiBudgetLedger ledger;
    private final AiJobRunService jobRunService;
    private final AiReviewItemService reviewItemService;
    private final AiOpsScheduler scheduler;
    private final AuditService auditService;
    private final AiPromptMasker detector;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    public AiOpsAdminService(AiGateway gateway, JdbcAiControlGate controlGate, JdbcAiBudgetLedger ledger,
            AiJobRunService jobRunService, AiReviewItemService reviewItemService, AiOpsScheduler scheduler,
            AuditService auditService, AiPromptMasker detector, JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate) {
        this.gateway = gateway;
        this.controlGate = controlGate;
        this.ledger = ledger;
        this.jobRunService = jobRunService;
        this.reviewItemService = reviewItemService;
        this.scheduler = scheduler;
        this.auditService = auditService;
        this.detector = detector;
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
    }

    public Map<String, Object> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("controls", controlGate.findAll());
        status.put("budget", ledger.snapshot());
        Map<String, Object> providers = new LinkedHashMap<>();
        Map<AiProvider, AiOpsScheduler.ProbeStatus> probes = scheduler.lastProbe();
        for (AiProvider provider : AiProvider.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("configured", gateway.isConfigured(provider));
            item.put("circuit", gateway.circuitState(provider).name());
            item.put("spendBlockedUntil", gateway.spendBlockedUntil(provider).map(Object::toString).orElse(null));
            item.put("lastProbe", probes.get(provider));
            providers.put(provider.name(), item);
        }
        status.put("providers", providers);
        status.put("probeScope", "THIS_SERVER");
        status.put("pendingReviewCount", reviewItemService.countPending());
        status.put("recentJobRuns", jobRunService.recentExcept(AiOpsScheduler.HEALTH_JOB_NAME, 10));
        return status;
    }

    public List<Map<String, Object>> recentCalls(int limit) {
        return jdbcTemplate.queryForList("SELECT call_id, request_id, task_name, source_name, provider, status, "
                        + "outcome, estimated_won, actual_won, input_tokens, output_tokens, latency_millis, created_at "
                        + "FROM ai_call_record ORDER BY call_id DESC LIMIT ?", Math.max(1, Math.min(limit, 200)));
    }

    public List<Map<String, Object>> jobRuns(int limit) {
        return jobRunService.recentExcept(AiOpsScheduler.HEALTH_JOB_NAME, limit);
    }

    public List<Map<String, Object>> reviewItems(String status, int limit) {
        return reviewItemService.list(TenantContext.requireTenantId(), status, limit);
    }

    public Map<String, Object> updateControl(Long userId, AiControlUpdateRequest request, String ipAddress,
            String userAgent) {
        String scope = request.scope().trim();
        validateScope(scope);
        if (detector.containsPersonalData(request.reason())) {
            throw new ValidationException("사유에 개인정보 형식이 있습니다");
        }
        return transactionTemplate.execute(status -> {
            Map<String, Object> before = controlGate.find(scope);
            controlGate.upsert(scope, request.enabled(), request.reason(), userId);
            Map<String, Object> after = controlGate.find(scope);
            auditService.logAuditRequired(userId, "AI_CONTROL_UPDATE", "AI_CONTROL", scope, before, after,
                    ipAddress, userAgent);
            return after;
        });
    }

    public Map<String, Object> decideReviewItem(Long userId, long itemId, AiReviewDecisionRequest request,
            String ipAddress, String userAgent) {
        String institution = TenantContext.requireTenantId();
        return transactionTemplate.execute(status -> {
            Map<String, Object> before = reviewItemService.find(institution, itemId);
            if (before == null) {
                throw new NotFoundException("점검 결과를 찾을 수 없습니다");
            }
            boolean decided;
            try {
                decided = reviewItemService.decide(itemId, request.approve(), userId, request.note());
            } catch (IllegalArgumentException e) {
                throw new ValidationException(e.getMessage());
            }
            if (!decided) {
                throw new DuplicateException("이미 판단한 점검 결과입니다");
            }
            Map<String, Object> after = reviewItemService.find(institution, itemId);
            auditService.logAuditRequired(userId, request.approve() ? "AI_REVIEW_APPROVE" : "AI_REVIEW_REJECT",
                    "AI_REVIEW_ITEM", Long.toString(itemId), before, after, ipAddress, userAgent);
            return after;
        });
    }

    static void validateScope(String scope) {
        if (JdbcAiControlGate.GLOBAL.equals(scope)) {
            return;
        }
        if (scope.startsWith("TASK:") && isEnumName(AiTask.class, scope.substring(5))) {
            return;
        }
        if (scope.startsWith("PROVIDER:") && isEnumName(AiProvider.class, scope.substring(9))) {
            return;
        }
        throw new ValidationException("알 수 없는 범위입니다");
    }

    private static <E extends Enum<E>> boolean isEnumName(Class<E> type, String name) {
        for (E value : type.getEnumConstants()) {
            if (value.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Map<String, String> circuitStates() {
        Map<String, String> states = new LinkedHashMap<>();
        for (AiProvider provider : AiProvider.values()) {
            states.put(provider.name(), gateway.circuitState(provider).name());
        }
        return states;
    }

    @Override
    public Map<String, Long> reviewCounts(String institution) {
        return reviewItemService.countByStatus(institution);
    }
}
