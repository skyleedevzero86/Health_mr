package com.sleekydz86.finance.operation;

import com.sleekydz86.core.operation.ExternalServiceStatusReader;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.dto.InstitutionResponse;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.permission.OperationPermission;
import com.sleekydz86.domain.permission.OperationPermissionGate;
import com.sleekydz86.finance.payment.recovery.PaymentRecoveryAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OperationStatusService {

    private final ObjectProvider<ExternalServiceStatusReader> externalServices;
    private final PaymentRecoveryAdminService paymentRecovery;
    private final InstitutionService institutionService;
    private final OperationPermissionGate permissions;

    @Transactional(readOnly = true)
    public OperationStatus status(Long userId) {
        ExternalServiceStatusReader ai = externalServices.getIfAvailable();
        return new OperationStatus(
                ai == null ? Map.of() : ai.circuitStates(),
                visibleInstitutions(userId).stream()
                        .map(institution -> toStatus(institution, ai))
                        .toList());
    }

    private List<InstitutionResponse> visibleInstitutions(Long userId) {
        if (TenantContext.isAdmin()) {
            return institutionService.findAllActive();
        }
        permissions.require(userId, OperationPermission.OPERATION_STATUS_VIEW);
        String institution = TenantContext.requireTenantId();
        return institutionService.findAllActive().stream()
                .filter(candidate -> institution.equals(candidate.getInstitutionCode()))
                .toList();
    }

    private InstitutionStatus toStatus(InstitutionResponse institution, ExternalServiceStatusReader ai) {
        String code = institution.getInstitutionCode();
        return new InstitutionStatus(code, institution.getInstitutionName(),
                ai == null ? Map.of() : ai.reviewCounts(code), paymentRecovery.countByState(code));
    }

    public record OperationStatus(Map<String, String> aiServices, List<InstitutionStatus> institutions) {
    }

    public record InstitutionStatus(String institutionCode, String institutionName,
                                    Map<String, Long> reviewItems, Map<String, Long> paymentRecovery) {
    }
}
