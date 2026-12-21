package com.sleekydz86.emrclinical.diagnosis;

import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateCounterEntity;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateCounterInitializer;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateCounterRepository;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateNumberIssuer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
    void 번호_형식은_기존_DC_날짜_네자리를_유지한다() {
        assertEquals("DC-20261221-0001", issuer.issue("T001", day));
    }

    @Test
    void 같은_기관_같은_날에는_번호가_하나씩_늘고_서버를_다시_만들어도_이어진다() {
        issuer.issue("T001", day);
        issuer.issue("T001", day);

        DiagnosisCertificateNumberIssuer afterRestart = new DiagnosisCertificateNumberIssuer(repository, initializer);

        assertEquals("DC-20261221-0003", afterRestart.issue("T001", day));
    }

    @Test
    void 기관이_다르면_순번을_따로_센다() {
        issuer.issue("T001", day);
        issuer.issue("T001", day);

        assertEquals("DC-20261221-0001", issuer.issue("T002", day));
    }

    @Test
    void 날짜가_바뀌면_순번이_다시_시작한다() {
        issuer.issue("T001", day);

        assertEquals("DC-20261222-0001", issuer.issue("T001", day.plusDays(1)));
    }

    @Test
    void 다른_요청이_카운터를_먼저_만들어도_잠그고_읽어서_이어_발급한다() {
        rows.put("T001|20261221", DiagnosisCertificateCounterEntity.start("T001|20261221"));
        doThrow(new DataIntegrityViolationException("중복")).when(initializer).ensureRow("T001|20261221");

        assertEquals("DC-20261221-0001", issuer.issue("T001", day));
    }

    @Test
    void 카운터를_끝내_찾지_못하면_발급을_멈춘다() {
        doAnswer(call -> null).when(initializer).ensureRow(anyString());

        assertThrows(IllegalStateException.class, () -> issuer.issue("T001", day));
    }

    @Test
    void 하루_한도를_넘으면_발급을_멈춘다() {
        DiagnosisCertificateCounterEntity counter = DiagnosisCertificateCounterEntity.start("T001|20261221");
        for (int i = 0; i < DiagnosisCertificateCounterEntity.MAX_VALUE; i++) {
            counter.issueNext();
        }
        rows.put("T001|20261221", counter);

        assertThrows(IllegalStateException.class, () -> issuer.issue("T001", day));
    }

    @Test
    void 여러_번_발급해도_번호는_모두_다르다() {
        String first = issuer.issue("T001", day);
        String second = issuer.issue("T001", day);

        assertNotEquals(first, second);
    }
}
