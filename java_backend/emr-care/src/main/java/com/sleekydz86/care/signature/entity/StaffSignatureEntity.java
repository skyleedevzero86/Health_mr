package com.sleekydz86.care.signature.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "StaffSignature")
@Table(name = "staff_signature", uniqueConstraints = {
        @UniqueConstraint(name = "uk_staff_signature_version", columnNames = {"intt_cd", "user_id", "version_no"}),
        @UniqueConstraint(name = "uk_staff_signature_active", columnNames = "active_owner"),
        @UniqueConstraint(name = "uk_staff_signature_object", columnNames = "object_key")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StaffSignatureEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "signature_id")
    private Long signatureId;

    @Column(name = "intt_cd", nullable = false, length = 10, updatable = false)
    private String inttCd;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "version_no", nullable = false, updatable = false)
    private int versionNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, updatable = false, columnDefinition = "VARCHAR(10)")
    private SignatureMethod method;

    @Column(name = "object_key", nullable = false, length = 300, updatable = false)
    private String objectKey;

    @Column(name = "sha256", nullable = false, updatable = false, columnDefinition = "CHAR(64)")
    private String sha256;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private int sizeBytes;

    @Column(name = "active_owner", length = 40)
    private String activeOwner;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", columnDefinition = "VARCHAR(10)")
    private SignatureEndReason endReason;

    public static StaffSignatureEntity register(String inttCd, Long userId, int versionNo, SignatureMethod method,
                                                String objectKey, String sha256, int sizeBytes) {
        StaffSignatureEntity signature = new StaffSignatureEntity();
        signature.inttCd = inttCd;
        signature.userId = userId;
        signature.versionNo = versionNo;
        signature.method = method;
        signature.objectKey = objectKey;
        signature.sha256 = sha256;
        signature.sizeBytes = sizeBytes;
        signature.activeOwner = ownerKey(inttCd, userId);
        signature.createdAt = LocalDateTime.now();
        return signature;
    }

    public static String ownerKey(String inttCd, Long userId) {
        return inttCd + ":" + userId;
    }

    public void end(SignatureEndReason reason) {
        if (activeOwner == null) {
            throw new IllegalStateException("이미 사용이 끝난 서명입니다.");
        }
        activeOwner = null;
        endedAt = LocalDateTime.now();
        endReason = reason;
    }

    public boolean isActive() {
        return activeOwner != null;
    }
}
