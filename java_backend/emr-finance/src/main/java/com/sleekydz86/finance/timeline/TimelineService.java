package com.sleekydz86.finance.timeline;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.history.PatientHistoryQuery;
import com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateQuery;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class TimelineService {

    public static final int SOURCE_LIMIT = 200;
    public static final int MAX_PAGE_SIZE = 100;

    private static final Map<RoleType, Set<TimelineType>> ALLOWED = Map.of(
            RoleType.DOCTOR, EnumSet.of(TimelineType.CHECKIN, TimelineType.RESERVATION, TimelineType.TREATMENT,
                    TimelineType.PRESCRIPTION, TimelineType.CERTIFICATE),
            RoleType.NURSE, EnumSet.of(TimelineType.CHECKIN, TimelineType.RESERVATION, TimelineType.TREATMENT,
                    TimelineType.PRESCRIPTION),
            RoleType.STAFF, EnumSet.of(TimelineType.CHECKIN, TimelineType.RESERVATION, TimelineType.PAYMENT,
                    TimelineType.CERTIFICATE),
            RoleType.PHARMACIST, EnumSet.of(TimelineType.PRESCRIPTION),
            RoleType.MEDICAL_RECORDS, EnumSet.of(TimelineType.TREATMENT, TimelineType.PRESCRIPTION, TimelineType.CERTIFICATE));

    private final PatientService patientService;
    private final UserService userService;
    private final AuditService auditService;
    private final PatientHistoryQuery historyQuery;
    private final PaymentRepository paymentRepository;
    private final DiagnosisCertificateQuery certificateQuery;

    public static Set<TimelineType> allowedFor(RoleType role) {
        if (role == RoleType.ADMIN) {
            return EnumSet.allOf(TimelineType.class);
        }
        return ALLOWED.getOrDefault(role, EnumSet.noneOf(TimelineType.class));
    }

    @Transactional
    public TimelinePage getTimeline(Long userId, Long patientNo, LocalDate from, LocalDate to,
                                    Set<TimelineType> requested, int page, int size) {
        String institution = TenantContext.requireTenantId();
        patientService.getPatientInInstitution(patientNo);
        Set<TimelineType> allowed = allowedFor(userService.getUserById(userId).getRole());
        Set<TimelineType> types = EnumSet.noneOf(TimelineType.class);
        types.addAll(allowed);
        if (requested != null && !requested.isEmpty()) {
            types.retainAll(requested);
        }
        auditService.logRead(userId, "PatientTimeline", "patient:" + patientNo, null);

        LocalDateTime start = from == null ? null : from.atStartOfDay();
        LocalDateTime end = to == null ? null : to.plusDays(1).atStartOfDay();
        List<TimelineEvent> all = new ArrayList<>();
        boolean truncated = false;
        PageRequest limit = PageRequest.of(0, SOURCE_LIMIT);

        if (types.contains(TimelineType.CHECKIN)) {
            var rows = historyQuery.checkIns(patientNo, institution);
            truncated |= rows.size() > SOURCE_LIMIT;
            rows.stream().sorted(Comparator.comparing(c -> c.getCheckInDate(), Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(SOURCE_LIMIT)
                    .forEach(c -> all.add(new TimelineEvent(TimelineType.CHECKIN, TimelineType.CHECKIN.getLabel(), c.getCheckInDate(),
                            "접수" + (c.getDepartmentEntity() != null ? " " + c.getDepartmentEntity().getName() : ""),
                            c.getCheckInStatus() == null ? null : c.getCheckInStatus().name(), String.valueOf(c.getCheckInId()), false)));
        }
        if (types.contains(TimelineType.RESERVATION)) {
            var rows = historyQuery.reservations(patientNo, institution,
                    PageRequest.of(0, SOURCE_LIMIT, Sort.by(Sort.Direction.DESC, "reservationDate")));
            truncated |= rows.getTotalElements() > SOURCE_LIMIT;
            rows.forEach(r -> all.add(new TimelineEvent(TimelineType.RESERVATION, TimelineType.RESERVATION.getLabel(), r.getReservationDate(),
                    "예약", r.getReservationStatus() == null ? null : r.getReservationStatus().name(), String.valueOf(r.getReservationId()), false)));
        }
        if (types.contains(TimelineType.TREATMENT)) {
            var rows = historyQuery.treatments(patientNo, institution,
                    PageRequest.of(0, SOURCE_LIMIT, Sort.by(Sort.Direction.DESC, "treatmentDate")));
            truncated |= rows.getTotalElements() > SOURCE_LIMIT;
            rows.forEach(t -> all.add(new TimelineEvent(TimelineType.TREATMENT, TimelineType.TREATMENT.getLabel(), t.getTreatmentDate(),
                    "진료" + (t.getTreatmentType() == null ? "" : " " + t.getTreatmentType().name()),
                    t.getTreatmentStatus() == null ? null : t.getTreatmentStatus().name(), String.valueOf(t.getTreatmentId()), false)));
        }
        if (types.contains(TimelineType.PRESCRIPTION)) {
            var rows = historyQuery.prescriptions(patientNo, institution,
                    PageRequest.of(0, SOURCE_LIMIT, Sort.by(Sort.Direction.DESC, "prescriptionDate")));
            truncated |= rows.getTotalElements() > SOURCE_LIMIT;
            rows.forEach(p -> all.add(new TimelineEvent(TimelineType.PRESCRIPTION, TimelineType.PRESCRIPTION.getLabel(), p.getPrescriptionDate(),
                    "처방", p.getPrescriptionStatus() == null ? null : p.getPrescriptionStatus().name(), String.valueOf(p.getPrescriptionId()), false)));
        }
        if (types.contains(TimelineType.PAYMENT)) {
            var rows = paymentRepository.findByPatientNoAndInttCd(patientNo, institution,
                    PageRequest.of(0, SOURCE_LIMIT, Sort.by(Sort.Direction.DESC, "paymentDate")));
            truncated |= rows.getTotalElements() > SOURCE_LIMIT;
            rows.forEach(p -> all.add(new TimelineEvent(TimelineType.PAYMENT, TimelineType.PAYMENT.getLabel(), p.getPaymentDate(),
                    "수납", p.getPaymentStatus() == null ? null : p.getPaymentStatus().name(), String.valueOf(p.getPaymentId()),
                    p.isAmountUndecided())));
        }
        if (types.contains(TimelineType.CERTIFICATE)) {
            var rows = certificateQuery.findByPatient_IdAndInttCd(patientNo, institution,
                    PageRequest.of(0, SOURCE_LIMIT, Sort.by(Sort.Direction.DESC, "issuedAt")));
            truncated |= rows.getTotalElements() > SOURCE_LIMIT;
            rows.forEach(c -> all.add(new TimelineEvent(TimelineType.CERTIFICATE, TimelineType.CERTIFICATE.getLabel(), c.getIssuedAt(),
                    "진단서", c.getStatus() == null ? null : c.getStatus().name(), String.valueOf(c.getCertificateId()), false)));
        }

        List<TimelineEvent> filtered = all.stream()
                .filter(e -> e.occurredAt() != null)
                .filter(e -> start == null || !e.occurredAt().isBefore(start))
                .filter(e -> end == null || e.occurredAt().isBefore(end))
                .sorted(Comparator.comparing(TimelineEvent::occurredAt).reversed())
                .toList();
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        int fromIndex = (int) Math.min((long) safePage * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());
        return new TimelinePage(filtered.subList(fromIndex, toIndex), filtered.size(), safePage, safeSize, allowed, truncated);
    }
}
