package com.sleekydz86.core.security.keycheck;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface EncryptionKeyCheckRepository extends Repository<EncryptionKeyCheckEntity, String> {

    Optional<EncryptionKeyCheckEntity> findById(String checkName);

    @Transactional
    @Modifying
    @Query(value = "INSERT INTO encryption_key_check (check_name, encrypted_label, label_hmac, created_at) "
            + "VALUES (:name, :encryptedLabel, :labelHmac, CURRENT_TIMESTAMP)", nativeQuery = true)
    int insertNew(@Param("name") String name,
                  @Param("encryptedLabel") String encryptedLabel,
                  @Param("labelHmac") String labelHmac);
}
