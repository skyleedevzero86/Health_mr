package com.sleekydz86.care.signeddocument.repository;

import com.sleekydz86.care.signeddocument.dto.MedicalDocumentItem;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentSearch;
import com.sleekydz86.care.signeddocument.dto.MedicalDocumentState;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentStatus;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class MedicalDocumentQuery {

    private static final String LATEST = " LEFT JOIN SignedDocument d ON d.inttCd = s.inttCd AND d.documentKind = :kind AND d.sourceId = %1$s"
            + " AND d.versionNo = (SELECT MAX(v.versionNo) FROM SignedDocument v WHERE v.inttCd = s.inttCd AND v.documentKind = :kind AND v.sourceId = %1$s)";

    private final EntityManager entityManager;

    private record Source(String id, String status, String treatment, String writtenAt, String from, String where) {
    }

    private static Source sourceOf(SignedDocumentKind kind) {
        return switch (kind) {
            case PRESCRIPTION -> new Source("s.prescriptionId", "s.prescriptionStatus", "s.treatmentEntity.treatmentId",
                    "s.prescriptionDate", "Prescription s JOIN s.patientEntity p JOIN s.prescriptionDoc u",
                    " AND s.prescriptionStatus <> :pending");
            case OPINION -> new Source("s.opinionId", "'WRITTEN'", "s.treatmentId", "s.createdAt",
                    "MedicalOpinion s JOIN Patient p ON p.patientNo.value = s.patientNo JOIN User u ON u.id = s.doctorId", "");
            case CERTIFICATE -> new Source("s.certificateId", "s.status", "NULLIF(1, 1)", "s.issuedAt",
                    "DiagnosisCertificateEntity s JOIN s.patient p JOIN s.doctor u", "");
        };
    }

    public Page<MedicalDocumentItem> findSources(String institution, SignedDocumentKind kind, MedicalDocumentSearch search,
                                                 Pageable pageable) {
        Source source = sourceOf(kind);
        Map<String, Object> values = new HashMap<>();
        values.put("institution", institution);
        values.put("kind", kind);
        if (kind == SignedDocumentKind.PRESCRIPTION) {
            values.put("pending", PrescriptionStatus.PENDING);
        }
        String from = " FROM " + source.from() + LATEST.formatted(source.id()) + " WHERE s.inttCd = :institution"
                + source.where() + conditions(search, "u.name", values);
        String select = "SELECT :kind, " + source.id() + ", " + source.status() + ", " + source.treatment()
                + ", p.patientNo.value, p.patientName, u.id, u.name, " + source.writtenAt()
                + ", d.signedId, d.versionNo, d.status, d.signedAt, d.endedAt, d.cancelReason";
        return page(select, from, " ORDER BY " + source.writtenAt() + " DESC, " + source.id() + " DESC", values, pageable);
    }

    public Page<MedicalDocumentItem> findIssued(String institution, Collection<SignedDocumentKind> kinds,
                                                MedicalDocumentSearch search, Pageable pageable) {
        Map<String, Object> values = new HashMap<>();
        values.put("institution", institution);
        values.put("kinds", kinds);
        String from = " FROM SignedDocument d JOIN Patient p ON p.patientNo.value = d.patientNo"
                + " WHERE d.inttCd = :institution AND d.documentKind IN :kinds" + conditions(search, "d.signerName", values);
        String select = "SELECT d.documentKind, d.sourceId, 'ISSUED', NULLIF(1, 1), p.patientNo.value, p.patientName, d.signerId, d.signerName,"
                + " d.signedAt, d.signedId, d.versionNo, d.status, d.signedAt, d.endedAt, d.cancelReason";
        return page(select, from, " ORDER BY d.signedAt DESC, d.signedId DESC", values, pageable);
    }

    private static String conditions(MedicalDocumentSearch search, String doctorName, Map<String, Object> values) {
        StringBuilder where = new StringBuilder();
        if (search.patientNo() != null) {
            where.append(" AND p.patientNo.value = :patientNo");
            values.put("patientNo", search.patientNo());
        }
        if (hasText(search.patientName())) {
            where.append(" AND LOCATE(:patientName, p.patientName) > 0");
            values.put("patientName", search.patientName().strip());
        }
        if (hasText(search.doctorName())) {
            where.append(" AND LOCATE(:doctorName, ").append(doctorName).append(") > 0");
            values.put("doctorName", search.doctorName().strip());
        }
        if (search.issuedFrom() != null) {
            where.append(" AND d.signedAt >= :issuedFrom");
            values.put("issuedFrom", search.issuedFrom().atStartOfDay());
        }
        if (search.issuedTo() != null) {
            where.append(" AND d.signedAt < :issuedTo");
            values.put("issuedTo", search.issuedTo().plusDays(1).atStartOfDay());
        }
        if (search.signed() != null) {
            where.append(search.signed() ? " AND d.signedId IS NOT NULL" : " AND d.signedId IS NULL");
        }
        if (search.state() == MedicalDocumentState.NOT_ISSUED) {
            where.append(" AND d.signedId IS NULL");
        } else if (search.state() != null) {
            where.append(" AND d.status = :state");
            values.put("state", SignedDocumentStatus.valueOf(search.state().name()));
        }
        return where.toString();
    }

    private Page<MedicalDocumentItem> page(String select, String from, String order, Map<String, Object> values, Pageable pageable) {
        Query rows = entityManager.createQuery(select + from + order)
                .setFirstResult(Math.toIntExact(pageable.getOffset())).setMaxResults(pageable.getPageSize());
        Query count = entityManager.createQuery("SELECT COUNT(*)" + from);
        values.forEach((name, value) -> {
            rows.setParameter(name, value);
            count.setParameter(name, value);
        });
        List<MedicalDocumentItem> items = ((List<?>) rows.getResultList()).stream().map(row -> item((Object[]) row)).toList();
        return new PageImpl<>(items, pageable, ((Number) count.getSingleResult()).longValue());
    }

    private static MedicalDocumentItem item(Object[] row) {
        return new MedicalDocumentItem((SignedDocumentKind) row[0], (Long) row[1], String.valueOf(row[2]),
                row[3] == null ? null : ((Number) row[3]).longValue(), (Long) row[4], (String) row[5], (Long) row[6], (String) row[7],
                (LocalDateTime) row[8], (Long) row[9], (Integer) row[10],
                row[11] == null ? MedicalDocumentState.NOT_ISSUED : MedicalDocumentState.valueOf(row[11].toString()),
                (LocalDateTime) row[12], (LocalDateTime) row[13], (String) row[14]);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
