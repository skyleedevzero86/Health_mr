package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.signeddocument.dto.MedicalDocumentItem;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentSearch;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.repository.MedicalDocumentQuery;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.type.RoleType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;

@Service
@RequiredArgsConstructor
public class MedicalDocumentSearchService {

    private static final int MAX_SIZE = 100;

    private final MedicalDocumentQuery documentQuery;
    private final UserMembershipQuery membershipQuery;
    private final AuditService auditService;

    @Transactional
    public Page<MedicalDocumentItem> sources(Long userId, SignedDocumentKind kind, MedicalDocumentSearch search,
                                              Pageable pageable) {
        requirePeriod(search);
        requireReadable(userId, kind);
        Page<MedicalDocumentItem> page = documentQuery.findSources(TenantContext.requireTenantId(), kind, search, limited(pageable));
        auditService.logRead(userId, SignedDocumentService.AUDIT_ENTITY, "list:" + kind + patient(search), null);
        return page;
    }

    @Transactional
    public Page<MedicalDocumentItem> issued(Long userId, SignedDocumentKind kind, MedicalDocumentSearch search,
                                             Pageable pageable) {
        requirePeriod(search);
        List<SignedDocumentKind> kinds = requireReadable(userId, kind);
        Page<MedicalDocumentItem> page = documentQuery.findIssued(TenantContext.requireTenantId(), kinds, search, limited(pageable));
        auditService.logRead(userId, SignedDocumentService.AUDIT_ENTITY, "history:" + (kind == null ? "ALL" : kind) + patient(search), null);
        return page;
    }

    private List<SignedDocumentKind> requireReadable(Long userId, SignedDocumentKind kind) {
        RoleType role = membershipQuery.requireActor(userId).getRole();
        List<SignedDocumentKind> kinds = Arrays.stream(SignedDocumentKind.values())
                .filter(each -> kind == null || each == kind).filter(each -> each.readableBy(role)).toList();
        if (kinds.isEmpty()) {
            throw new ForbiddenException("이 문서를 볼 수 있는 역할이 아닙니다.");
        }
        return kinds;
    }

    private static String patient(MedicalDocumentSearch search) {
        return search.patientNo() == null ? "" : " patient:" + search.patientNo();
    }

    private static Pageable limited(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_SIZE));
    }

    private static void requirePeriod(MedicalDocumentSearch search) {
        if (search.treatedFrom() != null && search.treatedTo() != null && search.treatedTo().isBefore(search.treatedFrom())) {
            throw new BusinessException("진료 기간의 끝날은 첫날보다 빠를 수 없습니다.");
        }
        if (search.issuedFrom() != null && search.issuedTo() != null && search.issuedTo().isBefore(search.issuedFrom())) {
            throw new BusinessException("발급 기간의 끝날은 첫날보다 빠를 수 없습니다.");
        }
    }
}
