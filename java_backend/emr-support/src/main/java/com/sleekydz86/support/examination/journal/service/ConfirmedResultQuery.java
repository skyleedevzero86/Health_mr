package com.sleekydz86.support.examination.journal.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.examination.entity.ExaminationResultEntity;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ConfirmedResultQuery {

    private final ExaminationResultRepository resultRepository;

    public List<ExaminationResultEntity> of(Long treatmentId) {
        return resultRepository.findConfirmed(treatmentId, TenantContext.requireTenantId());
    }
}
