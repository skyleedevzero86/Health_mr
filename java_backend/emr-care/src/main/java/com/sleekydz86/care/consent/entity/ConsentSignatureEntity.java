package com.sleekydz86.care.consent.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "ConsentSignature")
@Table(name = "consent_signatures",
        uniqueConstraints = @UniqueConstraint(name = "uk_consent_signatures_consent", columnNames = "consent_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConsentSignatureEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "signature_id")
    private Long signatureId;

    @Column(name = "consent_id", nullable = false)
    private Long consentId;

    @Column(name = "image_png", nullable = false, columnDefinition = "MEDIUMBLOB")
    private byte[] imagePng;

    @Column(name = "image_sha256", nullable = false, length = 64)
    private String imageSha256;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public static ConsentSignatureEntity of(Long consentId, byte[] imagePng, String imageSha256) {
        ConsentSignatureEntity signature = new ConsentSignatureEntity();
        signature.consentId = consentId;
        signature.imagePng = imagePng;
        signature.imageSha256 = imageSha256;
        signature.createdAt = LocalDateTime.now();
        return signature;
    }
}
