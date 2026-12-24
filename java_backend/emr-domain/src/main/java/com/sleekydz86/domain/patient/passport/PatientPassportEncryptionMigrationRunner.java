package com.sleekydz86.domain.patient.passport;

import com.sleekydz86.core.common.exception.ConstraintViolationDiagnostics;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.keycheck.KeyIntegrityGuard;
import com.sleekydz86.core.security.keycheck.KeyIntegrityState;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@ConditionalOnProperty(name = "patient.passport-encryption.migrate", havingValue = "true")
public class PatientPassportEncryptionMigrationRunner implements ApplicationRunner {

    static final int MAX_PLAINTEXT_LENGTH = 50;
    static final int MIN_BASE64_CIPHERTEXT_LENGTH = 40;
    private static final Pattern BASE64_SHAPE = Pattern.compile("^[A-Za-z0-9+/]+={0,2}$");
    private static final int PAGE_SIZE = 500;

    private final EntityManager entityManager;
    private final EncryptionService encryptionService;
    private final BlindIndexService blindIndexService;
    private final KeyIntegrityGuard guard;
    private final PlatformTransactionManager transactionManager;
    private final ApplicationContext applicationContext;
    private final Environment environment;
    private final boolean backupConfirmed;
    private final boolean exitAfterMigration;
    private final int batchSize;

    public PatientPassportEncryptionMigrationRunner(
            EntityManager entityManager,
            EncryptionService encryptionService,
            BlindIndexService blindIndexService,
            KeyIntegrityGuard guard,
            PlatformTransactionManager transactionManager,
            ApplicationContext applicationContext,
            Environment environment,
            @Value("${patient.passport-encryption.backup-confirmed:false}") boolean backupConfirmed,
            @Value("${patient.passport-encryption.exit-after-migration:true}") boolean exitAfterMigration,
            @Value("${patient.passport-encryption.batch-size:200}") int batchSize) {
        this.entityManager = entityManager;
        this.encryptionService = encryptionService;
        this.blindIndexService = blindIndexService;
        this.guard = guard;
        this.transactionManager = transactionManager;
        this.applicationContext = applicationContext;
        this.environment = environment;
        this.backupConfirmed = backupConfirmed;
        this.exitAfterMigration = exitAfterMigration;
        this.batchSize = Math.max(1, batchSize);
    }

    @Override
    public void run(ApplicationArguments args) {
        PassportMigrationResult result = migrate();
        log.info("여권번호 암호화 이관 종료 결과={}", result);
        if (!result.isSuccess()) {
            throw new IllegalStateException("여권번호 암호화 이관이 완료되지 않아 서비스를 시작하지 않습니다 결과=" + result.outcome());
        }
        if (exitAfterMigration) {
            System.exit(SpringApplication.exit(applicationContext, () -> 0));
        }
    }

    public PassportMigrationResult migrate() {
        if (!backupConfirmed) {
            log.error("백업 확인 설정 patient.passport-encryption.backup-confirmed 가 없어 이관을 시작하지 않습니다");
            return PassportMigrationResult.stopped(PassportMigrationResult.Outcome.NOT_STARTED_BACKUP_NOT_CONFIRMED);
        }
        if (environment.getProperty("app.scheduling.enabled", Boolean.class, true)) {
            log.error("스케줄러가 켜져 있어 이관을 시작하지 않습니다 app.scheduling.enabled=false 로 실행하세요");
            return PassportMigrationResult.stopped(PassportMigrationResult.Outcome.NOT_STARTED_SCHEDULING_ENABLED);
        }
        if (guard.state() != KeyIntegrityState.VERIFIED) {
            log.error("키 검증이 정상이 아니어서 이관을 시작하지 않습니다 상태={}", guard.state());
            return PassportMigrationResult.stopped(PassportMigrationResult.Outcome.NOT_STARTED_KEYS_NOT_VERIFIED);
        }
        if (!schemaReady()) {
            log.error("여권 열 길이 500 이상과 버전 열이 필요합니다 db/upgrade/mysql/up2__base.sql 의 환자 여권번호 절을 먼저 적용하세요");
            return PassportMigrationResult.stopped(PassportMigrationResult.Outcome.NOT_STARTED_SCHEMA_NOT_READY);
        }

        Classification before = classify();
        long unhealthyPersonalData = countUnhealthyPersonalData();
        if (before.hasBlockers() || unhealthyPersonalData > 0) {
            log.error("사전 검사 실패로 데이터를 바꾸지 않았습니다 {} 기존개인정보복호화실패={}", before, unhealthyPersonalData);
            return result(PassportMigrationResult.Outcome.PRECHECK_FAILED, before, unhealthyPersonalData, 0, 0, null);
        }

        long migrated = 0;
        long skippedChanged = 0;
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        long lastPatientNo = Long.MIN_VALUE;
        try {
            while (true) {
                long from = lastPatientNo;
                BatchOutcome batch = transaction.execute(status -> encryptBatch(from));
                if (batch == null || batch.read == 0) {
                    break;
                }
                migrated += batch.migrated;
                skippedChanged += batch.skipped;
                lastPatientNo = batch.lastPatientNo;
            }
        } catch (RuntimeException exception) {
            log.error("묶음 처리 실패로 이관을 멈춥니다 이미 끝난 묶음 건수={} {}", migrated,
                    ConstraintViolationDiagnostics.from(exception).describe());
            return result(PassportMigrationResult.Outcome.BATCH_FAILED, before, 0, migrated, skippedChanged, null);
        }

        Classification after = classify();
        boolean completed = skippedChanged == 0 && !after.hasBlockers() && after.plaintext == 0;
        PassportMigrationResult.Outcome outcome = completed
                ? PassportMigrationResult.Outcome.COMPLETED
                : PassportMigrationResult.Outcome.VERIFICATION_FAILED;
        if (!completed) {
            log.error("사후 검사 실패 {} 조건 변경으로 건너뜀={}", after, skippedChanged);
        }
        return result(outcome, before, 0, migrated, skippedChanged, after);
    }

    @SuppressWarnings("unchecked")
    private BatchOutcome encryptBatch(long afterPatientNo) {
        List<Object[]> rows = entityManager.createNativeQuery(
                "SELECT patient_no, patient_passport FROM patient WHERE patient_no > :last "
                        + "AND passport_enc_version IS NULL AND patient_passport IS NOT NULL AND patient_passport <> '' "
                        + "ORDER BY patient_no")
                .setParameter("last", afterPatientNo)
                .setMaxResults(batchSize)
                .getResultList();
        BatchOutcome outcome = new BatchOutcome();
        for (Object[] row : rows) {
            long patientNo = ((Number) row[0]).longValue();
            String original = String.valueOf(row[1]);
            outcome.read++;
            outcome.lastPatientNo = patientNo;
            if (legacyState(original) != LegacyState.PLAINTEXT) {
                throw new IllegalStateException("사전 검사 뒤 평문 규칙에 맞지 않는 값이 생겼습니다 환자번호=" + patientNo);
            }
            if (encryptRow(patientNo, original) == 1) {
                outcome.migrated++;
            } else {
                outcome.skipped++;
            }
        }
        return outcome;
    }

    private int encryptRow(long patientNo, String original) {
        return entityManager.createNativeQuery(
                "UPDATE patient SET patient_passport = :cipher, passport_enc_version = 1 "
                        + "WHERE patient_no = :patientNo AND patient_passport = :original AND passport_enc_version IS NULL")
                .setParameter("cipher", encryptionService.encrypt(original))
                .setParameter("patientNo", patientNo)
                .setParameter("original", original)
                .executeUpdate();
    }

    private boolean schemaReady() {
        Number versionColumn = (Number) entityManager.createNativeQuery(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = 'patient' AND column_name = 'passport_enc_version'").getSingleResult();
        Number length = (Number) entityManager.createNativeQuery(
                "SELECT MAX(character_maximum_length) FROM information_schema.columns WHERE table_schema = DATABASE() "
                        + "AND table_name = 'patient' AND column_name = 'patient_passport'").getSingleResult();
        return versionColumn.longValue() == 1 && length != null && length.longValue() >= 500;
    }

    @SuppressWarnings("unchecked")
    private Classification classify() {
        Classification classification = new Classification();
        long lastPatientNo = Long.MIN_VALUE;
        List<Object[]> page;
        do {
            page = entityManager.createNativeQuery(
                    "SELECT patient_no, patient_passport, passport_enc_version, passport_hmac FROM patient "
                            + "WHERE patient_no > :last ORDER BY patient_no")
                    .setParameter("last", lastPatientNo)
                    .setMaxResults(PAGE_SIZE)
                    .getResultList();
            for (Object[] row : page) {
                lastPatientNo = ((Number) row[0]).longValue();
                classification.add(
                        row[1] == null ? null : String.valueOf(row[1]),
                        row[2] == null ? null : ((Number) row[2]).intValue(),
                        row[3] == null ? null : String.valueOf(row[3]));
            }
        } while (page.size() == PAGE_SIZE);
        return classification;
    }

    @SuppressWarnings("unchecked")
    private long countUnhealthyPersonalData() {
        long unhealthy = 0;
        long lastPatientNo = Long.MIN_VALUE;
        List<Object[]> page;
        do {
            page = entityManager.createNativeQuery(
                    "SELECT patient_no, patient_rrn, patient_tel, patient_email FROM patient "
                            + "WHERE patient_no > :last ORDER BY patient_no")
                    .setParameter("last", lastPatientNo)
                    .setMaxResults(PAGE_SIZE)
                    .getResultList();
            for (Object[] row : page) {
                lastPatientNo = ((Number) row[0]).longValue();
                for (int i = 1; i < row.length; i++) {
                    Object value = row[i];
                    if (value != null && !String.valueOf(value).isEmpty()
                            && encryptionService.tryDecrypt(String.valueOf(value)).isEmpty()) {
                        unhealthy++;
                    }
                }
            }
        } while (page.size() == PAGE_SIZE);
        return unhealthy;
    }

    private LegacyState legacyState(String passport) {
        if (encryptionService.tryDecrypt(passport).isPresent()) {
            return LegacyState.UNEXPECTED_CIPHERTEXT;
        }
        if (passport.length() >= MIN_BASE64_CIPHERTEXT_LENGTH && BASE64_SHAPE.matcher(passport).matches()) {
            return LegacyState.UNEXPECTED_CIPHERTEXT;
        }
        if (passport.length() > MAX_PLAINTEXT_LENGTH || passport.chars().anyMatch(ch -> ch < 0x20 || ch == 0x7f)) {
            return LegacyState.INVALID_PLAINTEXT;
        }
        return LegacyState.PLAINTEXT;
    }

    private PassportMigrationResult result(PassportMigrationResult.Outcome outcome, Classification before,
                                           long unhealthyPersonalData, long migrated, long skippedChanged,
                                           Classification after) {
        return new PassportMigrationResult(outcome, before.plaintext, before.alreadyEncrypted, migrated, skippedChanged,
                unhealthyPersonalData, before.damaged, before.unsupportedVersion, before.contradictions,
                before.unexpectedCiphertext, before.invalidPlaintext, before.hashMismatch, before.hashMissing,
                after == null ? 0 : after.plaintext,
                after == null ? 0 : after.damaged,
                after == null ? 0 : after.hashMismatch,
                after == null ? 0 : after.hashMissing);
    }

    private enum LegacyState {
        PLAINTEXT,
        UNEXPECTED_CIPHERTEXT,
        INVALID_PLAINTEXT
    }

    private static final class BatchOutcome {
        long read;
        long migrated;
        long skipped;
        long lastPatientNo;
    }

    private final class Classification {
        long plaintext;
        long alreadyEncrypted;
        long damaged;
        long unsupportedVersion;
        long contradictions;
        long unexpectedCiphertext;
        long invalidPlaintext;
        long hashMismatch;
        long hashMissing;

        void add(String passport, Integer version, String storedHash) {
            boolean empty = passport == null || passport.isEmpty();
            if (version == null) {
                if (!empty) {
                    classifyLegacy(passport, storedHash);
                }
                return;
            }
            if (empty) {
                contradictions++;
                return;
            }
            if (version != 1) {
                unsupportedVersion++;
                return;
            }
            Optional<String> plain = encryptionService.tryDecrypt(passport);
            if (plain.isEmpty()) {
                damaged++;
                return;
            }
            alreadyEncrypted++;
            compareHash(plain.get(), storedHash);
        }

        private void classifyLegacy(String passport, String storedHash) {
            switch (legacyState(passport)) {
                case UNEXPECTED_CIPHERTEXT -> unexpectedCiphertext++;
                case INVALID_PLAINTEXT -> invalidPlaintext++;
                case PLAINTEXT -> {
                    plaintext++;
                    compareHash(passport, storedHash);
                }
            }
        }

        private void compareHash(String plain, String storedHash) {
            if (storedHash == null || storedHash.isEmpty()) {
                hashMissing++;
            } else if (!storedHash.equals(blindIndexService.hmacPassport(plain))) {
                hashMismatch++;
            }
        }

        boolean hasBlockers() {
            return damaged + unsupportedVersion + contradictions + unexpectedCiphertext + invalidPlaintext
                    + hashMismatch + hashMissing > 0;
        }

        @Override
        public String toString() {
            return "평문=" + plaintext + " 이미암호화=" + alreadyEncrypted + " 손상=" + damaged
                    + " 지원안함=" + unsupportedVersion + " 모순=" + contradictions + " 예상밖암호문=" + unexpectedCiphertext
                    + " 평문규칙위반=" + invalidPlaintext + " 해시불일치=" + hashMismatch + " 해시없음=" + hashMissing;
        }
    }
}
