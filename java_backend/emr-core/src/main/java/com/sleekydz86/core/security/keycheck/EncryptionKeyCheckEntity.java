package com.sleekydz86.core.security.keycheck;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "EncryptionKeyCheck")
@Table(name = "encryption_key_check")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EncryptionKeyCheckEntity {

    @Id
    @Column(name = "check_name", nullable = false, length = 50)
    private String checkName;

    @Column(name = "encrypted_label", nullable = false, length = 500)
    private String encryptedLabel;

    @Column(name = "label_hmac", nullable = false, length = 64)
    private String labelHmac;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
