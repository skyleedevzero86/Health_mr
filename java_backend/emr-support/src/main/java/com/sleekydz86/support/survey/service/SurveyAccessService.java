package com.sleekydz86.support.survey.service;

import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.survey.repository.SurveyLookupRepository;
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

    private final SurveyLookupRepository lookupRepository;
    private final AuditService auditService;
    private final TransactionTemplate denialTransaction;
    private final OperationPermissionGate permissions;

    public SurveyAccessService(SurveyLookupRepository lookupRepository, AuditService auditService,
                               PlatformTransactionManager transactionManager, OperationPermissionGate permissions) {
        this.permissions = permissions;
        this.lookupRepository = lookupRepository;
        this.auditService = auditService;
        this.denialTransaction = new TransactionTemplate(transactionManager);
        this.denialTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public String requireManager(Long userId) {
        return require(userId, false);
    }

    public String requireViewer(Long userId) {
        return require(userId, true);
    }

    private String require(Long userId, boolean readOnly) {
        String institution = TenantContext.requireTenantId();
        if (TenantContext.isAdmin() && userId != null) {
            return institution;
        }
        boolean allowed = userId != null
                && worksAsOtherThan(userId, institution, List.of(RoleType.ADMIN, RoleType.WAIT))
                && (permissions.isAllowed(userId, OperationPermission.SURVEY_MANAGE)
                || readOnly && worksAsOtherThan(userId, institution, List.of(RoleType.STAFF))
                && permissions.isAllowed(userId, OperationPermission.SURVEY_VIEW));
        if (!allowed) {
            recordDenial(userId, institution);
            throw new ForbiddenException("설문 관리 권한이 없습니다.");
        }
        return institution;
    }

    private boolean worksAsOtherThan(Long userId, String institution, List<RoleType> roles) {
        return !lookupRepository.staffIds(List.of(userId), institution, AccountStatus.ACTIVE, roles).isEmpty();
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
