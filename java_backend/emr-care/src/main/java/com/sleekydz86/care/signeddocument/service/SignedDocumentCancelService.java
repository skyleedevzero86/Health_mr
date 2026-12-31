package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentEntity;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentStatus;
import com.sleekydz86.care.signeddocument.repository.SignedDocumentRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.type.RoleType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SignedDocumentCancelService {

    private static final int REASON_LENGTH = 200;

    private final SignedDocumentRepository documentRepository;
    private final UserMembershipQuery membershipQuery;
    private final AuditService auditService;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancel(Long actorId, Long signedId, String reason) {
        String institution = TenantContext.requireTenantId();
        SignedDocumentKind kind = documentRepository.findKind(signedId, institution)
                .orElseThrow(() -> new NotFoundException("서명한 문서를 찾을 수 없습니다."));
        if (kind.signed()) {
            MedicalActGuard.requireClinician();
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("취소 사유를 입력해 주세요.");
        }
        membershipQuery.lockMembership(actorId, institution);
        membershipQuery.requireActor(actorId);
        RoleType role = membershipQuery.lockActiveRole(actorId).orElse(null);
        if (!kind.signed()) {
            SignedDocumentService.requireDesk(role);
        } else if (role != RoleType.DOCTOR) {
            throw new ForbiddenException("발급한 문서는 이 병원에서 근무하는 의사만 취소할 수 있습니다.");
        }
        SignedDocumentEntity document = documentRepository.lockDocument(signedId, institution)
                .orElseThrow(() -> new NotFoundException("서명한 문서를 찾을 수 없습니다."));
        if (document.getStatus() != SignedDocumentStatus.ISSUED) {
            throw new BusinessException("이미 취소했거나 변경 전 문서입니다.");
        }
        cancel(actorId, document, reason);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelBySource(Long actorId, SignedDocumentKind kind, Long sourceId, String reason) {
        documentRepository.lockActive(SignedDocumentEntity.sourceKey(TenantContext.requireTenantId(), kind, sourceId))
                .ifPresent(document -> cancel(actorId, document,
                        reason == null || reason.isBlank() ? kind.title() + " 원본 취소" : reason));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void supersedeBySource(Long actorId, SignedDocumentKind kind, Long sourceId, String reason) {
        documentRepository.lockActive(SignedDocumentEntity.sourceKey(TenantContext.requireTenantId(), kind, sourceId))
                .ifPresent(document -> supersede(actorId, document, reason));
    }

    void supersede(Long actorId, SignedDocumentEntity document, String reason) {
        String kept = shortened(reason);
        document.supersede(actorId, kept);
        documentRepository.saveAndFlush(document);
        auditService.logAuditRequired(actorId, "DOCUMENT_SUPERSEDE", SignedDocumentService.AUDIT_ENTITY,
                String.valueOf(document.getSignedId()), "status=ISSUED",
                "status=SUPERSEDED version=" + document.getVersionNo() + " reason=" + kept, null, null);
    }

    private static String shortened(String reason) {
        String kept = reason.strip();
        return kept.length() > REASON_LENGTH ? kept.substring(0, REASON_LENGTH) : kept;
    }

    private void cancel(Long actorId, SignedDocumentEntity document, String reason) {
        document.cancel(actorId, shortened(reason));
        documentRepository.saveAndFlush(document);
        auditService.logAuditRequired(actorId, "DOCUMENT_CANCEL", SignedDocumentService.AUDIT_ENTITY,
                String.valueOf(document.getSignedId()), "status=ISSUED", "status=CANCELLED version=" + document.getVersionNo(),
                null, null);
    }
}
