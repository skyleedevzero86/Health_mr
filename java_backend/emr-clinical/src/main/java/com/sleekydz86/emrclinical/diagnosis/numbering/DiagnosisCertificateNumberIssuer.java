package com.sleekydz86.emrclinical.diagnosis.numbering;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

@Component
@RequiredArgsConstructor
public class DiagnosisCertificateNumberIssuer {

    private static final DateTimeFormatter DATE_PART = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final DiagnosisCertificateCounterRepository counterRepository;
    private final DiagnosisCertificateCounterInitializer counterInitializer;

    @Transactional(propagation = Propagation.MANDATORY)
    public String issue(String institution, LocalDate date) {
        String datePart = date.format(DATE_PART);
        String counterKey = institution + "|" + datePart;
        try {
            counterInitializer.ensureRow(counterKey);
        } catch (DataIntegrityViolationException alreadyCreatedByAnotherRequest) {
            // 다른 요청이 먼저 만들었으므로 아래에서 잠그고 읽는다
        }
        DiagnosisCertificateCounterEntity counter = counterRepository.findForUpdate(counterKey)
                .orElseThrow(() -> new IllegalStateException("진단서 번호 카운터를 만들지 못해 발급을 멈춥니다."));
        return "DC-" + datePart + "-" + String.format("%04d", counter.issueNext());
    }
}
