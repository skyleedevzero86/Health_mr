package com.sleekydz86.emrclinical.diagnosis;

import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateCounterEntity;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateCounterInitializer;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateCounterRepository;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateNumberIssuer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DiagnosisCertificateNumberIssuerTest {

    private final LocalDate day = LocalDate.of(2026, 12, 21);
    private DiagnosisCertificateCounterRepository repository;
    private DiagnosisCertificateCounterInitializer initializer;
    private DiagnosisCertificateNumberIssuer issuer;
    private Map<String, DiagnosisCertificateCounterEntity> rows;

    @BeforeEach
    void setUp() {
        rows = new HashMap<>();
        repository = mock(DiagnosisCertificateCounterRepository.class);
        initializer = mock(DiagnosisCertificateCounterInitializer.class);
        doAnswer(call -> {
            rows.putIfAbsent(call.getArgument(0), DiagnosisCertificateCounterEntity.start(call.getArgument(0)));
            return null;
        }).when(initializer).ensureRow(anyString());
        when(repository.findForUpdate(anyString())).thenAnswer(call -> Optional.ofNullable(rows.get(call.<String>getArgument(0))));
        issuer = new DiagnosisCertificateNumberIssuer(repository, initializer);
    }

    @Test
    @DisplayName("번호 형식은 기존 DC 날짜 네자리를 유지한다")
    void keepsExistingCertificateNumberFormat() {
        // given
        String expected = "DC-20261221-0001";

        // when
        String issued = issuer.issue("T001", day);

        // then
        assertEquals(expected, issued);
    }

    @Test
    @DisplayName("같은 기관 같은 날에는 번호가 하나씩 늘고 서버를 다시 만들어도 이어진다")
    void incrementsSequencePerTenantAndDayAndContinuesAfterRestart() {
        // given
        issuer.issue("T001", day);
        issuer.issue("T001", day);
        DiagnosisCertificateNumberIssuer afterRestart = new DiagnosisCertificateNumberIssuer(repository, initializer);

        // when
        String issued = afterRestart.issue("T001", day);

        // then
        assertEquals("DC-20261221-0003", issued);
    }

    @Test
    @DisplayName("기관이 다르면 순번을 따로 센다")
    void countsSequenceSeparatelyPerTenant() {
        // given
        issuer.issue("T001", day);
        issuer.issue("T001", day);

        // when
        String issued = issuer.issue("T002", day);

        // then
        assertEquals("DC-20261221-0001", issued);
    }

    @Test
    @DisplayName("날짜가 바뀌면 순번이 다시 시작한다")
    void restartsSequenceWhenDateChanges() {
        // given
        issuer.issue("T001", day);

        // when
        String issued = issuer.issue("T001", day.plusDays(1));

        // then
        assertEquals("DC-20261222-0001", issued);
    }

    @Test
    @DisplayName("다른 요청이 카운터를 먼저 만들어도 잠그고 읽어서 이어 발급한다")
    void locksAndReadsCounterWhenAnotherRequestCreatedItFirst() {
        // given
        rows.put("T001|20261221", DiagnosisCertificateCounterEntity.start("T001|20261221"));
        doThrow(new DataIntegrityViolationException("중복")).when(initializer).ensureRow("T001|20261221");

        // when
        String issued = issuer.issue("T001", day);

        // then
        assertEquals("DC-20261221-0001", issued);
    }

    @Test
    @DisplayName("카운터를 끝내 찾지 못하면 발급을 멈춘다")
    void stopsIssuingWhenCounterCannotBeFound() {
        // given
        doAnswer(call -> null).when(initializer).ensureRow(anyString());

        // when
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> issuer.issue("T001", day));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("하루 한도를 넘으면 발급을 멈춘다")
    void stopsIssuingWhenDailyLimitIsExceeded() {
        // given
        DiagnosisCertificateCounterEntity counter = DiagnosisCertificateCounterEntity.start("T001|20261221");
        for (int i = 0; i < DiagnosisCertificateCounterEntity.MAX_VALUE; i++) {
            counter.issueNext();
        }
        rows.put("T001|20261221", counter);

        // when
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> issuer.issue("T001", day));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("하루 한도는 4자리 순번의 최댓값 9999 이고 9999번째 번호는 4자리이며 다음은 거부되고 값은 그대로다")
    void dailyLimitIsNineNineNineNineAndLastNumberHasFourDigits() {
        // given
        assertEquals(9999, DiagnosisCertificateCounterEntity.MAX_VALUE);
        DiagnosisCertificateCounterEntity counter = DiagnosisCertificateCounterEntity.start("T001|20261221");
        for (int i = 0; i < DiagnosisCertificateCounterEntity.MAX_VALUE - 1; i++) {
            counter.issueNext();
        }
        rows.put("T001|20261221", counter);

        // when
        String last = issuer.issue("T001", day);
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> issuer.issue("T001", day));

        // then
        assertEquals("DC-20261221-9999", last);
        assertEquals(16, last.length());
        assertNotNull(thrown);
        assertEquals(9999, rows.get("T001|20261221").getCurrentValue());
    }

    @Test
    @DisplayName("여러 번 발급해도 번호는 모두 다르다")
    void issuedNumbersAreAllDistinct() {
        // given
        String first = issuer.issue("T001", day);

        // when
        String second = issuer.issue("T001", day);

        // then
        assertNotEquals(first, second);
    }
}
