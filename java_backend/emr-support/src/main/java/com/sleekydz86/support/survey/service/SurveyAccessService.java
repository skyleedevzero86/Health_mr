package com.sleekydz86.support.survey.service;

import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.survey.repository.SurveyLookupRepository;
import com.sleekydz86.support.survey.repository.SurveyManagerGrantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

@Service
public class SurveyAccessService {

    private static final Logger log = LoggerFactory.getLogger(SurveyAccessService.class);

    private final SurveyManagerGrantRepository grantRepository;
    private final SurveyLookupRepository lookupRepository;
    private final AuditService auditService;
    private final TransactionTemplate denialTransaction;
    private final OperationPermissionGate permissions;

    public SurveyAccessService(SurveyManagerGrantRepository grantRepository, SurveyLookupRepository lookupRepository,
                               AuditService auditService, PlatformTransactionManager transactionManager,
                               OperationPermissionGate permissions) {
        this.permissions = permissions;
        this.grantRepository = grantRepository;
        this.lookupRepository = lookupRepository;
        this.auditService = auditService;
        this.denialTransaction = new TransactionTemplate(transactionManager);
        this.denialTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public String requireManager(Long userId) {
        String institution = TenantContext.requireTenantId();
        if (TenantContext.isAdmin() && userId != null) {
            return institution;
        }
        boolean allowed = userId != null
                && !lookupRepository.staffIds(List.of(userId), institution, AccountStatus.ACTIVE,
                List.of(RoleType.ADMIN, RoleType.WAIT)).isEmpty()
                && (grantRepository.existsByInttCdAndUserIdAndActiveMarker(institution, userId, 1)
                || permissions.isAllowed(userId, OperationPermission.SURVEY_MANAGE));
        if (!allowed) {
            recordDenial(userId, institution);
            throw new ForbiddenException("설문 관리 권한이 없습니다.");
        }
        return institution;
    }

    private void recordDenial(Long userId, String institution) {
        if (userId == null) {
            return;
        }
        try {
            denialTransaction.executeWithoutResult(status -> auditService.logAuditRequired(userId, "DENY",
                    "SurveyManage", institution, null, "설문 관리 거부", null, null));
        } catch (RuntimeException error) {
            log.error("설문 관리 거부 감사 기록에 실패했습니다. 권한은 거부합니다. 사용자 번호={} 기관={} 오류 종류={}",
                    userId, institution, error.getClass().getSimpleName());
        }
    }
}
