package com.sleekydz86.core.security.keycheck;

import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.security.encryption.EncryptionService;
import com.sleekydz86.core.security.encryption.KeyCheckCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KeyIntegrityVerifierTest {

    private static final String RRN = "900101-1234567";

    private EncryptionKeyCheckRepository repository;
    private KeyCheckDataProbe probe;
    private EncryptionService goodEncryption;
    private BlindIndexService goodHmac;
    private KeyIntegrityGuard guard;

    @BeforeEach
    void setUp() {
        repository = mock(EncryptionKeyCheckRepository.class);
        probe = mock(KeyCheckDataProbe.class);
        goodEncryption = encryption(EncryptionService.generateSecretKey());
        goodHmac = new BlindIndexService("hmac-key-good");
        guard = new KeyIntegrityGuard();
    }

    private EncryptionService encryption(String key) {
        EncryptionService service = new EncryptionService();
        ReflectionTestUtils.setField(service, "secretKeyString", key);
        return service;
    }

    private KeyIntegrityVerifier verifier(EncryptionService encryption, BlindIndexService hmac, boolean initialize) {
        return new KeyIntegrityVerifier(repository, probe, new KeyCheckCodec(encryption, hmac), guard, initialize);
    }

    private static final EncryptedColumn RRN_COLUMN = new EncryptedColumn("patient", "patient_rrn", "patient_no");

    private EncryptionKeyCheckEntity row(String encryptedLabel, String labelHmac) {
        EncryptionKeyCheckEntity entity = mock(EncryptionKeyCheckEntity.class);
        when(entity.getEncryptedLabel()).thenReturn(encryptedLabel);
        when(entity.getLabelHmac()).thenReturn(labelHmac);
        return entity;
    }

    private EncryptionKeyCheckEntity goodRow() {
        KeyCheckCodec codec = new KeyCheckCodec(goodEncryption, goodHmac);
        return row(codec.encryptedLabel(), codec.labelHmac());
    }

    @Test
    @DisplayName("기존 개인정보가 없는 새 DB에서는 키 확인 행을 만들고 정상으로 본다")
    void createsRowOnEmptyDatabase() {
        // given
        EncryptionKeyCheckEntity created = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME))
                .thenReturn(Optional.empty(), Optional.of(created));
        when(probe.hasEncryptedPersonalData()).thenReturn(false);

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        verify(repository, times(1)).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("두 인스턴스가 동시에 만들려 해 삽입이 충돌하면 먼저 만든 행으로 검증한다")
    void usesRowCreatedByOtherInstanceOnConflict() {
        // given
        EncryptionKeyCheckEntity created = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME))
                .thenReturn(Optional.empty(), Optional.of(created));
        when(probe.hasEncryptedPersonalData()).thenReturn(false);
        when(repository.insertNew(anyString(), anyString(), anyString()))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
    }

    @Test
    @DisplayName("행이 이미 있고 키가 같으면 정상이며 삽입하지 않는다")
    void verifiesExistingRowWithoutInsert() {
        // given
        EncryptionKeyCheckEntity existing = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.of(existing));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("암호화 키만 틀리면 암호화 키 불일치로 분류한다")
    void detectsWrongEncryptionKey() {
        // given
        EncryptionKeyCheckEntity existing = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.of(existing));
        when(probe.sampleRrnCiphertexts(anyInt())).thenReturn(List.of(goodEncryption.encrypt(RRN)));

        // when
        KeyIntegrityState state = verifier(encryption(EncryptionService.generateSecretKey()), goodHmac, false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.ENCRYPTION_KEY_MISMATCH);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("블라인드 인덱스 키만 틀리면 해시 키 불일치로 분류한다")
    void detectsWrongHmacKey() {
        // given
        EncryptionKeyCheckEntity existing = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.of(existing));

        // when
        KeyIntegrityState state = verifier(goodEncryption, new BlindIndexService("hmac-key-other"), false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.HMAC_KEY_MISMATCH);
    }

    @Test
    @DisplayName("두 키가 모두 틀리면 둘 다 불일치로 분류한다")
    void detectsBothKeysWrong() {
        // given
        EncryptionKeyCheckEntity existing = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.of(existing));

        // when
        KeyIntegrityState state = verifier(encryption(EncryptionService.generateSecretKey()),
                new BlindIndexService("hmac-key-other"), false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.BOTH_KEYS_MISMATCH);
    }

    @Test
    @DisplayName("키 확인 행이 손상되어도 다시 만들거나 덮어쓰지 않고 차단 상태로 둔다")
    void doesNotRecreateCorruptedRow() {
        // given
        EncryptionKeyCheckEntity corrupted = row("손상된-암호문", "0000");
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.of(corrupted));
        when(probe.sampleRrnCiphertexts(anyInt())).thenReturn(List.of(goodEncryption.encrypt(RRN)));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.BOTH_KEYS_MISMATCH);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("기존 개인정보가 있고 명시 설정이 없으면 행을 만들지 않고 차단 상태로 둔다")
    void blocksExistingDataWithoutExplicitInitialization() {
        // given
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.empty());
        when(probe.hasEncryptedPersonalData()).thenReturn(true);

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("기존 데이터가 모두 유효해도 명시 설정이 없으면 행을 만들지 않는다")
    void blocksValidExistingDataWithoutExplicitInitialization() {
        // given
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.empty());
        when(probe.hasEncryptedPersonalData()).thenReturn(true);
        when(probe.readRrnPairs(null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{1L, goodEncryption.encrypt(RRN), goodHmac.hmacRrn(RRN)}));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, false).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("명시 설정이 있고 기존 암호문과 해시가 모두 맞으면 행을 만든다")
    void initializesFromValidExistingData() {
        // given
        EncryptionKeyCheckEntity created = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME))
                .thenReturn(Optional.empty(), Optional.of(created));
        when(probe.hasEncryptedPersonalData()).thenReturn(true);
        when(probe.readRrnPairs(null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{1L, goodEncryption.encrypt(RRN), goodHmac.hmacRrn(RRN)}));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        verify(repository, times(1)).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("기존 암호문 중 복호화에 실패하는 것이 있으면 행을 만들지 않는다")
    void refusesInitializationWhenCiphertextFails() {
        // given
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.empty());
        when(probe.hasEncryptedPersonalData()).thenReturn(true);
        List<Object[]> rows = new ArrayList<>();
        rows.add(new Object[]{1L, goodEncryption.encrypt(RRN), goodHmac.hmacRrn(RRN)});
        rows.add(new Object[]{2L, "깨진-암호문", null});
        when(probe.readRrnPairs(null, 500)).thenReturn(rows);

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("기존 해시가 현재 블라인드 인덱스 키와 맞지 않으면 행을 만들지 않는다")
    void refusesInitializationWhenHmacMismatches() {
        // given
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.empty());
        when(probe.hasEncryptedPersonalData()).thenReturn(true);
        when(probe.readRrnPairs(null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{1L, goodEncryption.encrypt(RRN), new BlindIndexService("hmac-key-other").hmacRrn(RRN)}));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("해시를 검증할 수 있는 기존 행이 하나도 없으면 행을 만들지 않는다")
    void refusesInitializationWithoutVerifiableHmac() {
        // given
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.empty());
        when(probe.hasEncryptedPersonalData()).thenReturn(true);
        when(probe.readRrnPairs(null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{1L, goodEncryption.encrypt(RRN), null}));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("명시 초기화 때 환자 외 표의 암호화 열에 복호화 안 되는 값이 있으면 행을 만들지 않는다")
    void refusesInitializationWhenOtherTableCiphertextFails() {
        // given
        EncryptedColumn userEmail = new EncryptedColumn("users", "email", "id");
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.empty());
        when(probe.hasEncryptedPersonalData()).thenReturn(true);
        when(probe.encryptedColumns()).thenReturn(List.of(RRN_COLUMN, userEmail));
        when(probe.readCiphertexts(RRN_COLUMN, null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{1L, goodEncryption.encrypt(RRN)}));
        when(probe.readCiphertexts(userEmail, null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{7L, encryption(EncryptionService.generateSecretKey()).encrypt("staff@example.com")}));
        when(probe.readRrnPairs(null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{1L, goodEncryption.encrypt(RRN), goodHmac.hmacRrn(RRN)}));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.CHECK_ROW_MISSING);
        verify(repository, never()).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("명시 초기화 때 모든 암호화 열이 복호화되고 해시가 맞으면 행을 만든다")
    void initializesWhenAllEncryptedColumnsDecrypt() {
        // given
        EncryptedColumn userEmail = new EncryptedColumn("users", "email", "id");
        EncryptionKeyCheckEntity created = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.empty(), Optional.of(created));
        when(probe.hasEncryptedPersonalData()).thenReturn(true);
        when(probe.encryptedColumns()).thenReturn(List.of(RRN_COLUMN, userEmail));
        when(probe.readCiphertexts(RRN_COLUMN, null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{1L, goodEncryption.encrypt(RRN)}));
        when(probe.readCiphertexts(userEmail, null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{7L, goodEncryption.encrypt("staff@example.com")}));
        when(probe.readRrnPairs(null, 500)).thenReturn(List.<Object[]>of(
                new Object[]{1L, goodEncryption.encrypt(RRN), goodHmac.hmacRrn(RRN)}));

        // when
        KeyIntegrityState state = verifier(goodEncryption, goodHmac, true).verify();

        // then
        assertThat(state).isEqualTo(KeyIntegrityState.VERIFIED);
        verify(repository, times(1)).insertNew(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("기동 단계 검증이 실패하면 차단 상태를 기록하고 예외로 기동을 멈춘다")
    void startupFailsWhenVerificationFails() {
        // given
        EncryptionKeyCheckEntity existing = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.of(existing));
        KeyIntegrityVerifier wrongKey = verifier(encryption(EncryptionService.generateSecretKey()), goodHmac, false);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(wrongKey::afterSingletonsInstantiated);

        // then
        assertThat(thrown).isInstanceOf(KeyIntegrityException.class);
        assertThat(((KeyIntegrityException) thrown).getState()).isEqualTo(KeyIntegrityState.ENCRYPTION_KEY_MISMATCH);
        assertThat(guard.state()).isEqualTo(KeyIntegrityState.ENCRYPTION_KEY_MISMATCH);
    }

    @Test
    @DisplayName("기동 단계 검증이 통과하면 정상 상태로 바꾸고 기동을 이어간다")
    void startupContinuesWhenVerified() {
        // given
        EncryptionKeyCheckEntity existing = goodRow();
        when(repository.findById(KeyIntegrityVerifier.CHECK_NAME)).thenReturn(Optional.of(existing));

        // when
        verifier(goodEncryption, goodHmac, false).afterSingletonsInstantiated();

        // then
        assertThat(guard.state()).isEqualTo(KeyIntegrityState.VERIFIED);
    }
}
