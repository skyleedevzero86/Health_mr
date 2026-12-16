package com.sleekydz86.domain.patient.service.generators;

import com.sleekydz86.domain.patient.numbering.PatientNumberCounterEntity;
import com.sleekydz86.domain.patient.numbering.PatientNumberCounterRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class SequenceBasedGenerator implements PatientNumberGenerator {

    private final PatientNumberCounterRepository counterRepository;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long generate() {
        PatientNumberCounterEntity counter = counterRepository.findForUpdate(PatientNumberCounterEntity.PATIENT)
                .orElseThrow(() -> new IllegalStateException("환자 번호 카운터가 없어 등록을 멈춥니다."));
        return counter.issueNext();
    }
}
