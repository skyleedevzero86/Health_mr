package com.sleekydz86.fhir.patientchange;

import com.sleekydz86.fhir.hl7v2.Hl7v2AdtCodec;
import com.sleekydz86.fhir.hl7v2.Hl7v2AdtData;
import com.sleekydz86.fhir.hl7v2.Hl7v2Message;
import com.sleekydz86.fhir.hl7v2.Hl7v2Segment;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

record ReceivedPatient(Long patientNo, String name, LocalDate birth, String gender, LocalDateTime sentAt) {

    private static final int MAX_NAME = 50;
    private static final int MAX_IDENTIFIERS = 50;
    private static final int FULL_TIMESTAMP = 14;
    private static final int CLOCK_GAP_MINUTES = 10;

    static ReceivedPatient of(Hl7v2AdtData data, Hl7v2Message message, LocalDateTime now) {
        long patients = message.segments().stream().filter(segment -> segment.name().equals("PID")).count();
        Hl7v2Segment pid = message.segment("PID");
        return new ReceivedPatient(patients == 1 ? ourNumber(message, pid.field(3)) : null,
                patients == 1 ? fullName(message, pid.field(5)) : null,
                data.birthDate(), "U".equals(data.gender()) ? null : data.gender(), sentAt(data, message, now));
    }

    private static Long ourNumber(Hl7v2Message message, String field) {
        List<String> identifiers = message.repetitions(field);
        if (identifiers.size() > MAX_IDENTIFIERS) {
            return null;
        }
        Long found = null;
        for (String identifier : identifiers) {
            String issuer = message.component(identifier, 4);
            String namespace = message.namespace(issuer);
            if (!message.plain(namespace)) {
                return null;
            }
            if (!Hl7v2AdtCodec.FACILITY_ID.equals(namespace)) {
                continue;
            }
            if (!namespace.equals(issuer)) {
                return null;
            }
            String number = message.component(identifier, 1);
            if (found != null || !number.matches("[1-9][0-9]{0,7}")) {
                return null;
            }
            found = Long.valueOf(number);
        }
        return found;
    }

    private static String fullName(Hl7v2Message message, String field) {
        boolean divided = !message.repetition(field, 2).isEmpty();
        for (int part = 2; part <= 6; part++) {
            divided |= !message.component(field, part).isBlank();
        }
        String name = message.component(field, 1).strip();
        boolean usable = message.plain(name) && name.length() <= MAX_NAME && name.chars().noneMatch(Character::isISOControl)
                && name.codePoints().anyMatch(Character::isLetter) && name.indexOf('\uFFFD') < 0;
        return divided || !usable ? null : name;
    }

    private static LocalDateTime sentAt(Hl7v2AdtData data, Hl7v2Message message, LocalDateTime now) {
        boolean full = message.text(message.segment("MSH").field(7)).length() == FULL_TIMESTAMP;
        return full && data.sentAt() != null && !data.sentAt().isAfter(now.plusMinutes(CLOCK_GAP_MINUTES)) ? data.sentAt() : null;
    }
}
