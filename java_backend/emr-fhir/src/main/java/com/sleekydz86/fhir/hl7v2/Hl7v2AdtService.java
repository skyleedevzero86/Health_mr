package com.sleekydz86.fhir.hl7v2;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class Hl7v2AdtService {

    private final PatientService patientService;

    public String buildAdt(Long userId, Long patientNo, String event, String reason) {
        String eventType = event == null || event.isBlank() ? "A04" : event.strip().toUpperCase(Locale.ROOT);
        if (!eventType.equals("A01") && !eventType.equals("A04")) {
            throw new ValidationException("이벤트는 A01 또는 A04여야 합니다.");
        }
        PatientEntity patient = patientService.readPatientWithAudit(userId, patientNo, reason);
        LocalDateTime now = LocalDateTime.now();
        Hl7v2AdtData data = new Hl7v2AdtData(newControlId(), eventType, Hl7v2AdtCodec.FACILITY_ID, "HOSPITAL", now,
                String.valueOf(patient.getPatientNoValue()), patient.getPatientName(), patient.getPatientBirth(),
                toHl7Gender(patient.getPatientGender()), eventType.equals("A01") ? "I" : "O", "", "");
        return Hl7v2AdtCodec.build(data, "", "");
    }

    public String validate(String raw) {
        LocalDateTime now = LocalDateTime.now();
        try {
            Hl7v2AdtData data = Hl7v2AdtCodec.read(raw);
            return Hl7v2Ack.accept(data.controlId(), newControlId(), now);
        } catch (Hl7v2Exception e) {
            return Hl7v2Ack.forFailure(e, newControlId(), now);
        }
    }

    public static String toHl7Gender(String gender) {
        if (gender == null) {
            return "U";
        }
        return switch (gender.strip().toUpperCase(Locale.ROOT)) {
            case "MALE", "M", "남", "남성" -> "M";
            case "FEMALE", "F", "여", "여성" -> "F";
            case "OTHER", "O" -> "O";
            default -> "U";
        };
    }

    private static String newControlId() {
        return "HMR" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
    }
}
