package com.sleekydz86.care.signature.service;

import com.sleekydz86.care.document.storage.DocumentObjectStorage;
import com.sleekydz86.care.signature.dto.MySignatureResponse;
import com.sleekydz86.care.signature.dto.SignatureRegisterRequest;
import com.sleekydz86.care.signature.entity.SignatureEndReason;
import com.sleekydz86.care.signature.entity.StaffSignatureEntity;
import com.sleekydz86.care.signature.repository.StaffSignatureRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.auth.service.PasswordRecheckService;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.domain.user.service.StaffLeaveListener;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.type.RoleType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class StaffSignatureService implements StaffLeaveListener {

    private static final int BROWSER_LENGTH = 500;
    private static final String AUDIT_ENTITY = "STAFF_SIGNATURE";

    private final StaffSignatureRepository signatureRepository;
    private final DocumentObjectStorage storage;
    private final PasswordRecheckService passwordRecheckService;
    private final UserMembershipQuery membershipQuery;
    private final AuditService auditService;
    private final PlatformTransactionManager transactionManager;

    @Transactional(readOnly = true)
    public MySignatureResponse get(Long userId) {
        MedicalActGuard.requireClinician();
        return response(TenantContext.requireTenantId(), userId);
    }

    public byte[] image(Long userId) {
        MedicalActGuard.requireClinician();
        StaffSignatureEntity signature = active(TenantContext.requireTenantId(), userId);
        byte[] content = content(signature);
        auditService.logRead(userId, AUDIT_ENTITY, String.valueOf(signature.getSignatureId()), null);
        return content;
    }

    public MySignatureResponse register(Long userId, SignatureRegisterRequest request) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();
        if (request == null || request.method() == null) {
            throw new ValidationException("서명 등록 방법을 골라 주세요.");
        }
        byte[] png = SignatureImage.clean(request.imagePngBase64());
        requireDoctor(membershipQuery.requireMember(userId).getRole());
        passwordRecheckService.require(userId, request.password());
        String objectKey = "signatures/%s/%d/%s.png".formatted(institution, userId, UUID.randomUUID());
        storage.put(objectKey, png, "image/png");
        return asLockedDoctor(userId, institution, () -> {
            List<StaffSignatureEntity> before =
                    signatureRepository.findByInttCdAndUserIdOrderByVersionNoDesc(institution, userId);
            before.stream().filter(StaffSignatureEntity::isActive)
                    .forEach(signature -> signature.end(SignatureEndReason.CHANGED));
            signatureRepository.flush();
            int versionNo = before.isEmpty() ? 1 : before.get(0).getVersionNo() + 1;
            StaffSignatureEntity saved = signatureRepository.saveAndFlush(StaffSignatureEntity.register(institution,
                    userId, versionNo, request.method(), objectKey, sha256(png), png.length));
            audit(userId, versionNo == 1 ? "SIGNATURE_REGISTER" : "SIGNATURE_CHANGE", saved);
            return response(institution, userId);
        });
    }

    public MySignatureResponse stop(Long userId, String password) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();
        passwordRecheckService.require(userId, password);
        return asLockedDoctor(userId, institution, () -> {
            StaffSignatureEntity signature = active(institution, userId);
            signature.end(SignatureEndReason.STOPPED);
            signatureRepository.flush();
            audit(userId, "SIGNATURE_STOP", signature);
            return response(institution, userId);
        });
    }

    @Transactional(readOnly = true)
    public Optional<SigningImage> findForSigning(Long userId) {
        MedicalActGuard.requireClinician();
        return signatureRepository.findByActiveOwner(StaffSignatureEntity.ownerKey(TenantContext.requireTenantId(), userId))
                .map(signature -> new SigningImage(signature.getSignatureId(), signature.getVersionNo(), content(signature)));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireSigner(Long userId, Long signatureId) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();
        lockDoctor(userId, institution);
        if (!active(institution, userId).getSignatureId().equals(signatureId)) {
            throw new DuplicateException("미리보기 뒤에 서명이 바뀌었습니다. 다시 확인해 주세요.");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void left(Long actorId, Long userId, String institutionCode, String reason) {
        signatureRepository.findByActiveOwner(StaffSignatureEntity.ownerKey(institutionCode, userId))
                .ifPresent(signature -> endForLeaver(actorId, signature, reason));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leftAll(Long actorId, Long userId, String reason) {
        signatureRepository.findByUserIdAndActiveOwnerIsNotNull(userId)
                .forEach(signature -> endForLeaver(actorId, signature, reason));
    }

    private void endForLeaver(Long actorId, StaffSignatureEntity signature, String reason) {
        signature.end(SignatureEndReason.STOPPED);
        signatureRepository.saveAndFlush(signature);
        auditService.logAuditRequired(actorId, "SIGNATURE_LEFT", AUDIT_ENTITY, String.valueOf(signature.getSignatureId()), null,
                "institution=" + signature.getInttCd() + " reason=" + reason, null, null);
    }

    private byte[] content(StaffSignatureEntity signature) {
        byte[] content = storage.get(signature.getObjectKey());
        if (!sha256(content).equals(signature.getSha256())) {
            throw new BusinessException("저장된 서명이 등록한 것과 다릅니다. 서명을 다시 등록해 주세요.");
        }
        return content;
    }

    private MySignatureResponse asLockedDoctor(Long userId, String institution, Supplier<MySignatureResponse> work) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return transaction.execute(status -> {
            lockDoctor(userId, institution);
            return work.get();
        });
    }

    private void lockDoctor(Long userId, String institution) {
        membershipQuery.lockMembership(userId, institution);
        membershipQuery.requireMember(userId);
        requireDoctor(membershipQuery.lockActiveRole(userId).orElse(null));
    }

    private static void requireDoctor(RoleType role) {
        if (role != RoleType.DOCTOR) {
            throw new ForbiddenException("서명은 이 병원에서 근무하는 의사 본인만 다룰 수 있습니다.");
        }
    }

    private StaffSignatureEntity active(String institution, Long userId) {
        return signatureRepository.findByActiveOwner(StaffSignatureEntity.ownerKey(institution, userId))
                .orElseThrow(() -> new NotFoundException("지금 쓰는 서명이 없습니다."));
    }

    private MySignatureResponse response(String institution, Long userId) {
        return MySignatureResponse.of(
                signatureRepository.findByInttCdAndUserIdOrderByVersionNoDesc(institution, userId));
    }

    private void audit(Long userId, String action, StaffSignatureEntity signature) {
        String address = null;
        String browser = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            address = attributes.getRequest().getRemoteAddr();
            browser = shorten(attributes.getRequest().getHeader("User-Agent"));
        }
        auditService.logAuditRequired(userId, action, AUDIT_ENTITY, String.valueOf(signature.getSignatureId()), null,
                "version=" + signature.getVersionNo() + " method=" + signature.getMethod(), address, browser);
    }

    private static String shorten(String browser) {
        return browser != null && browser.length() > BROWSER_LENGTH ? browser.substring(0, BROWSER_LENGTH) : browser;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
