package com.sleekydz86.emrclinical.prescription.statistics;

import com.sleekydz86.core.common.time.DayEnd;
import java.util.List;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PrescriptionStatisticsService {

    private final PrescriptionRepository prescriptionRepository;

    public PrescriptionStatisticsResponse getDailyStatistics(LocalDate date) {
        return summarize(findInInstitution(date, date)).date(date).build();
    }

    public PrescriptionStatisticsResponse getPeriodStatistics(LocalDate startDate, LocalDate endDate) {
        return summarize(findInInstitution(startDate, endDate)).startDate(startDate).endDate(endDate).build();
    }

    public PrescriptionStatisticsResponse getDoctorStatistics(Long doctorId, LocalDate startDate, LocalDate endDate) {
        List<PrescriptionEntity> prescriptions = findInInstitution(startDate, endDate).stream()
                .filter(p -> p.getPrescriptionDoc() != null && doctorId.equals(p.getPrescriptionDoc().getId()))
                .toList();
        return summarize(prescriptions).doctorId(doctorId).startDate(startDate).endDate(endDate).build();
    }

    private List<PrescriptionEntity> findInInstitution(LocalDate startDate, LocalDate endDate) {
        return prescriptionRepository.findByPeriodAndInttCd(
                startDate.atStartOfDay(), DayEnd.of(endDate), TenantContext.requireTenantId());
    }

    private PrescriptionStatisticsResponse.PrescriptionStatisticsResponseBuilder summarize(
            List<PrescriptionEntity> prescriptions) {
        Map<PrescriptionType, Long> typeCount = new HashMap<>();
        for (PrescriptionType type : PrescriptionType.values()) {
            typeCount.put(type, prescriptions.stream().filter(p -> p.getPrescriptionType() == type).count());
        }
        return PrescriptionStatisticsResponse.builder()
                .totalCount((long) prescriptions.size())
                .prescribedCount(countOf(prescriptions, PrescriptionStatus.PRESCRIBED))
                .dispensedCount(countOf(prescriptions, PrescriptionStatus.DISPENSED))
                .pendingCount(countOf(prescriptions, PrescriptionStatus.PENDING))
                .cancelledCount(countOf(prescriptions, PrescriptionStatus.CANCELLED))
                .typeCount(typeCount);
    }

    private static Long countOf(List<PrescriptionEntity> prescriptions, PrescriptionStatus status) {
        return prescriptions.stream().filter(p -> p.getPrescriptionStatus() == status).count();
    }
}
