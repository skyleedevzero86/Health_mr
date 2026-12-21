package com.sleekydz86.emrclinical.diagnosis.numbering;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class DiagnosisCertificateCounterInitializer {

    private final DiagnosisCertificateCounterRepository counterRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ensureRow(String counterKey) {
        if (!counterRepository.existsById(counterKey)) {
            counterRepository.saveAndFlush(DiagnosisCertificateCounterEntity.start(counterKey));
        }
    }
}
