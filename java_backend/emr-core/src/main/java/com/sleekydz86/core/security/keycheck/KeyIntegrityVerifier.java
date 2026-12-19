package com.sleekydz86.core.security.keycheck;

import com.sleekydz86.core.security.encryption.KeyCheckCodec;
import com.sleekydz86.core.security.encryption.KeyCheckCodec.RrnMatch;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Slf4j
@Component
public class KeyIntegrityVerifier implements SmartInitializingSingleton {

    public static final String CHECK_NAME = "default";
    static final int PAGE_SIZE = 500;
    private static final int SAMPLE_SIZE = 5;

    private final EncryptionKeyCheckRepository repository;
    private final KeyCheckDataProbe probe;
    private final KeyCheckCodec codec;
    private final KeyIntegrityGuard guard;
    private final boolean initializeExisting;

    public KeyIntegrityVerifier(EncryptionKeyCheckRepository repository,
                                KeyCheckDataProbe probe,
                                KeyCheckCodec codec,
                                KeyIntegrityGuard guard,
                                @Value("${encryption.key-check.initialize-existing:false}") boolean initializeExisting) {
        this.repository = repository;
        this.probe = probe;
        this.codec = codec;
        this.guard = guard;
        this.initializeExisting = initializeExisting;
    }

    @Override
    public void afterSingletonsInstantiated() {
        KeyIntegrityState result = verify();
        guard.update(result);
        if (result != KeyIntegrityState.VERIFIED) {
            log.error("키 검증 실패 상태={} 서비스를 시작하지 않습니다", result);
            throw new KeyIntegrityException(result);
        }
        log.info("암호화 키와 블라인드 인덱스 키 검증 정상");
    }

    public KeyIntegrityState verify() {
        Optional<EncryptionKeyCheckEntity> row = repository.findById(CHECK_NAME);
        if (row.isPresent()) {
            return check(row.get());
        }
        if (!probe.hasEncryptedPersonalData()) {
            return createFromCurrentKeys();
        }
        if (initializeExisting) {
            return initializeFromExistingData();
        }
        log.error("키 확인 행이 없고 기존 개인정보가 있습니다. 설정 encryption.key-check.initialize-existing 으로 명시 실행이 필요합니다");
        return KeyIntegrityState.CHECK_ROW_MISSING;
    }

    private KeyIntegrityState createFromCurrentKeys() {
        try {
            repository.insertNew(CHECK_NAME, codec.encryptedLabel(), codec.labelHmac());
            log.info("신규 DB 로 판단해 키 확인 행을 만들었습니다");
        } catch (DataIntegrityViolationException exception) {
            log.info("다른 인스턴스가 키 확인 행을 먼저 만들어 그 행으로 검증합니다");
        }
        return repository.findById(CHECK_NAME).map(this::check).orElse(KeyIntegrityState.CHECK_ROW_MISSING);
    }

    private KeyIntegrityState initializeFromExistingData() {
        long decryptFailures = 0;
        long decryptChecked = 0;
        for (EncryptedColumn column : probe.encryptedColumns()) {
            long[] counts = countDecryptFailures(column);
            decryptChecked += counts[0];
            decryptFailures += counts[1];
            if (counts[1] > 0) {
                log.error("기존 암호화 열 복호화 실패 표={} 열={} 실패={}", column.table(), column.column(), counts[1]);
            }
        }
        long hmacVerified = 0;
        long hmacMismatches = 0;
        long rrnDecryptFailures = 0;
        Long lastPatientNo = null;
        List<Object[]> page;
        do {
            page = probe.readRrnPairs(lastPatientNo, PAGE_SIZE);
            for (Object[] row : page) {
                lastPatientNo = ((Number) row[0]).longValue();
                RrnMatch match = codec.checkRrn(asString(row[1]), asString(row[2]));
                switch (match) {
                    case MATCH -> hmacVerified++;
                    case MISMATCH -> hmacMismatches++;
                    case DECRYPT_FAILED -> rrnDecryptFailures++;
                    case NO_HASH -> {
                    }
                }
            }
        } while (page.size() == PAGE_SIZE);
        if (decryptFailures > 0 || rrnDecryptFailures > 0 || hmacMismatches > 0 || hmacVerified == 0) {
            log.error("기존 데이터 검증 실패로 키 확인 행을 만들지 않습니다 복호화검사={} 복호화실패={} 주민번호복호화실패={} 해시불일치={} 해시검증성공={}",
                    decryptChecked, decryptFailures, rrnDecryptFailures, hmacMismatches, hmacVerified);
            return KeyIntegrityState.CHECK_ROW_MISSING;
        }
        log.info("기존 데이터 검증 통과 복호화검사={} 해시검증성공={} 키 확인 행을 만듭니다", decryptChecked, hmacVerified);
        return createFromCurrentKeys();
    }

    private long[] countDecryptFailures(EncryptedColumn column) {
        long checked = 0;
        long failures = 0;
        Object lastId = null;
        List<Object[]> page;
        do {
            page = probe.readCiphertexts(column, lastId, PAGE_SIZE);
            for (Object[] row : page) {
                lastId = row[0];
                checked++;
                if (!codec.decrypts(asString(row[1]))) {
                    failures++;
                }
            }
        } while (page.size() == PAGE_SIZE);
        return new long[]{checked, failures};
    }

    private KeyIntegrityState check(EncryptionKeyCheckEntity row) {
        boolean encryptionOk = codec.labelDecrypts(row.getEncryptedLabel());
        boolean hmacOk = codec.labelHmacMatches(row.getLabelHmac());
        if (encryptionOk && hmacOk) {
            return KeyIntegrityState.VERIFIED;
        }
        KeyIntegrityState state = encryptionOk ? KeyIntegrityState.HMAC_KEY_MISMATCH
                : hmacOk ? KeyIntegrityState.ENCRYPTION_KEY_MISMATCH : KeyIntegrityState.BOTH_KEYS_MISMATCH;
        log.error("키 확인 행과 불일치 상태={} 원인 추정={}", state, classifyCause(encryptionOk));
        return state;
    }

    private String classifyCause(boolean encryptionOk) {
        if (encryptionOk) {
            return "블라인드 인덱스 키 불일치 또는 확인 행 손상";
        }
        List<String> samples = probe.sampleRrnCiphertexts(SAMPLE_SIZE);
        if (samples.isEmpty()) {
            return "표본 없음 키 불일치 또는 확인 행 손상 구분 불가";
        }
        boolean samplesOk = samples.stream().allMatch(codec::decrypts);
        return samplesOk ? "확인 행 손상 의심" : "암호화 키 불일치 의심";
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
