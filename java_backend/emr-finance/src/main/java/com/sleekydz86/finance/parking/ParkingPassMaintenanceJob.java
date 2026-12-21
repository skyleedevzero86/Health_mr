package com.sleekydz86.finance.parking;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.finance.certfee.CertificateFeeRepository;
import com.sleekydz86.finance.certfee.CertificateFeeService;
import com.sleekydz86.finance.common.BusinessClock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(name = "parking.maintenance.enabled", havingValue = "true", matchIfMissing = true)
public class ParkingPassMaintenanceJob {

    private final ParkingPassService passService;
    private final ParkingPassRepository passRepository;
    private final CertificateFeeRepository feeRepository;
    private final CertificateFeeService feeService;
    private final BusinessClock clock;
    private final int retentionDays;
    private final int purgeBatch;

    public ParkingPassMaintenanceJob(ParkingPassService passService, ParkingPassRepository passRepository,
                                     CertificateFeeRepository feeRepository, CertificateFeeService feeService,
                                     BusinessClock clock,
                                     @Value("${parking.vehicle-retention-days:30}") int retentionDays,
                                     @Value("${parking.purge-batch:200}") int purgeBatch) {
        this.passService = passService;
        this.passRepository = passRepository;
        this.feeRepository = feeRepository;
        this.feeService = feeService;
        this.clock = clock;
        this.retentionDays = retentionDays;
        this.purgeBatch = purgeBatch;
    }

    @Scheduled(fixedDelayString = "${parking.maintenance.interval:PT10M}",
            initialDelayString = "${parking.maintenance.initial-delay:PT5M}")
    public void run() {
        java.util.Set<String> institutions = new java.util.TreeSet<>(passRepository.findInstitutionsWithIssued());
        institutions.addAll(feeRepository.findInstitutionsWithUnflaggedPaid(
                com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity.CertificateStatus.REVOKED));
        for (String inttCd : institutions) {
            TenantContext.clear();
            TenantContext.setTenantIds(List.of(inttCd));
            TenantContext.setTenantId(inttCd);
            try {
                try {
                    ParkingPassService.ReconcileResult result = passService.reconcile(inttCd);
                    if (result.expired() > 0 || result.cancelled() > 0) {
                        log.info("주차 면제권 정리: 기관={} 만료={} 취소={}", inttCd, result.expired(), result.cancelled());
                    }
                } catch (RuntimeException e) {
                    log.warn("주차 면제권 정리 실패 다음 주기에 다시 시도합니다: 기관={}", inttCd, e);
                }
                try {
                    int refundFlagged = feeService.reconcileRefundRequired(inttCd);
                    if (refundFlagged > 0) {
                        log.info("환불 필요 표시 대조: 기관={} 표시={}", inttCd, refundFlagged);
                    }
                } catch (RuntimeException e) {
                    log.warn("환불 필요 표시 대조 실패 다음 주기에 다시 시도합니다: 기관={}", inttCd, e);
                }
            } finally {
                TenantContext.clear();
            }
        }
        try {
            int purged = passService.purgeVehicles(clock.now(), retentionDays, purgeBatch);
            if (purged > 0) {
                log.info("차량번호 원문 파기: {}건", purged);
            }
        } catch (RuntimeException e) {
            log.warn("차량번호 원문 파기 실패 다음 주기에 다시 시도합니다", e);
        }
    }
}
