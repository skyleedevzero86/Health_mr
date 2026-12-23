package com.sleekydz86.emrclinical.diagnosis.service;

import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class DiagnosisCertificateQuery {

    private final DiagnosisCertificateRepository repository;

    public Optional<DiagnosisCertificateEntity> findByIdAndInttCd(Long id, String inttCd) {
        return repository.findByIdAndInttCd(id, inttCd);
    }

    public Optional<DiagnosisCertificateEntity> findByIdAndInttCdForShare(Long id, String inttCd) {
        return repository.findByIdAndInttCdForShare(id, inttCd);
    }

    public Optional<DiagnosisCertificateEntity> findByIdAndInttCdForUpdate(Long id, String inttCd) {
        return repository.findByIdAndInttCdForUpdate(id, inttCd);
    }

    public Page<DiagnosisCertificateEntity> findByPatient_IdAndInttCd(Long patientNo, String inttCd, Pageable pageable) {
        return repository.findByPatient_IdAndInttCd(patientNo, inttCd, pageable);
    }
}
