package com.sleekydz86.support.equipment.integration.service;

import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.encryption.MarkedSecretConverter;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(name = "equipment.integration-encryption.migrate", havingValue = "true")
public class EquipmentIntegrationEncryptionRunner implements ApplicationRunner {

    private final EntityManager entityManager;
    private final MarkedSecretConverter converter;
    private final TransactionTemplate transaction;
    private final boolean backupConfirmed;

    public EquipmentIntegrationEncryptionRunner(EntityManager entityManager, EncryptionService encryptionService,
            PlatformTransactionManager transactionManager,
            @Value("${equipment.integration-encryption.backup-confirmed:false}") boolean backupConfirmed) {
        this.entityManager = entityManager;
        this.converter = new MarkedSecretConverter(encryptionService);
        this.transaction = new TransactionTemplate(transactionManager);
        this.backupConfirmed = backupConfirmed;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("장비 연동 비밀값 암호화 이관 완료 건수={}", migrate());
    }

    public int migrate() {
        if (!backupConfirmed) {
            throw new IllegalStateException("백업 확인 설정 equipment.integration-encryption.backup-confirmed 가 없어 이관을 시작하지 않습니다");
        }
        return transaction.execute(status -> encryptPlainRows());
    }

    @SuppressWarnings("unchecked")
    private int encryptPlainRows() {
        List<Object[]> rows = entityManager.createNativeQuery(
                "SELECT integration_id, api_key, api_secret FROM equipment_integration "
                        + "WHERE (api_key <> '' AND api_key NOT LIKE :mark) OR (api_secret <> '' AND api_secret NOT LIKE :mark) "
                        + "ORDER BY integration_id FOR UPDATE")
                .setParameter("mark", MarkedSecretConverter.MARK + "%")
                .getResultList();
        for (Object[] row : rows) {
            entityManager.createNativeQuery("UPDATE equipment_integration SET api_key = :key, api_secret = :secret WHERE integration_id = :id")
                    .setParameter("key", encrypted(row[0], (String) row[1]))
                    .setParameter("secret", encrypted(row[0], (String) row[2]))
                    .setParameter("id", row[0])
                    .executeUpdate();
        }
        return rows.size();
    }

    private String encrypted(Object id, String value) {
        if (value == null || value.startsWith(MarkedSecretConverter.MARK)) {
            return value;
        }
        if (EquipmentIntegrationService.isTooLong(value)) {
            throw new IllegalStateException("비밀값이 너무 길어 이관을 멈추고 모두 되돌립니다 연동번호=" + id);
        }
        return converter.convertToDatabaseColumn(value);
    }
}
