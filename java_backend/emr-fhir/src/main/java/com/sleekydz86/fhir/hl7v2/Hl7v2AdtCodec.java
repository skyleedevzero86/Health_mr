package com.sleekydz86.fhir.hl7v2;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class Hl7v2AdtCodec {

    public static final String VERSION = "2.5.1";
    public static final String FACILITY_ID = "HEALTH_MR";
    private static final int MAX_CONTROL_ID = 20;
    private static final Set<String> EVENTS = Set.of("A01", "A04");
    private static final Set<String> GENDERS = Set.of("M", "F", "O", "U");
    private static final Set<String> CLASSES = Set.of("I", "O", "E");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final DateTimeFormatter TS_STRICT = DateTimeFormatter.ofPattern("uuuuMMddHHmmss")
            .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE_STRICT = DateTimeFormatter.ofPattern("uuuuMMdd")
            .withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private Hl7v2AdtCodec() {
    }

    public static String build(Hl7v2AdtData data, String receivingApplication, String receivingFacility) {
        if (!EVENTS.contains(data.eventType())) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.UNSUPPORTED, "지원하지 않는 이벤트입니다.");
        }
        if (data.gender() != null && !GENDERS.contains(data.gender())
                || data.patientClass() != null && !CLASSES.contains(data.patientClass())) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.INVALID, "성별이나 환자 구분 코드가 올바르지 않습니다.");
        }
        Hl7v2Writer writer = new Hl7v2Writer();
        String[] msh = new String[11];
        msh[0] = Hl7v2Writer.escape(data.sendingApplication());
        msh[1] = Hl7v2Writer.escape(data.sendingFacility());
        msh[2] = Hl7v2Writer.escape(receivingApplication);
        msh[3] = Hl7v2Writer.escape(receivingFacility);
        msh[4] = data.sentAt().format(TS);
        msh[5] = "";
        msh[6] = "ADT^" + data.eventType() + "^ADT_A01";
        msh[7] = Hl7v2Writer.escape(data.controlId());
        msh[8] = "P";
        msh[9] = VERSION;
        writer.msh(new String[]{msh[0], msh[1], msh[2], msh[3], msh[4], msh[5], msh[6], msh[7], msh[8], msh[9]});
        writer.segment("EVN", data.eventType(), data.sentAt().format(TS));
        writer.segment("PID", "1", "", Hl7v2Writer.escape(data.patientNo()) + "^^^" + FACILITY_ID + "^MR", "",
                Hl7v2Writer.escape(data.patientName()), "",
                data.birthDate() == null ? "" : data.birthDate().format(DATE),
                data.gender() == null ? "U" : data.gender());
        String[] pv1 = new String[19];
        java.util.Arrays.fill(pv1, "");
        pv1[0] = "1";
        pv1[1] = data.patientClass() == null ? "O" : data.patientClass();
        pv1[2] = Hl7v2Writer.escape(data.location());
        pv1[18] = Hl7v2Writer.escape(data.visitNumber());
        writer.segment("PV1", pv1);
        return writer.build();
    }

    public static Hl7v2AdtData read(String raw) {
        Hl7v2Message message = Hl7v2Message.parse(raw);
        Hl7v2Segment msh = message.segment("MSH");
        String controlId = message.text(msh.field(10));
        String type = message.component(msh.field(9), 1);
        String event = message.component(msh.field(9), 2);
        if (!"ADT".equals(type) || !EVENTS.contains(event)) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.UNSUPPORTED,
                    "지원하지 않는 메시지 종류입니다.",
                    List.of(new Hl7v2Error("UNSUPPORTED_TYPE", "MSH", 9, "ADT A01 A04만 받습니다.")), controlId);
        }
        List<Hl7v2Error> errors = new ArrayList<>();
        if (controlId.isBlank()) {
            errors.add(new Hl7v2Error("REQUIRED", "MSH", 10, "메시지 제어 번호가 필요합니다."));
        } else if (controlId.length() > MAX_CONTROL_ID) {
            errors.add(new Hl7v2Error("LENGTH", "MSH", 10, "메시지 제어 번호가 너무 깁니다."));
            controlId = controlId.substring(0, MAX_CONTROL_ID);
        }
        if (!VERSION.equals(message.text(msh.field(12))) && !message.text(msh.field(12)).startsWith("2.")) {
            errors.add(new Hl7v2Error("VERSION", "MSH", 12, "HL7 2.x 버전이어야 합니다."));
        }
        LocalDateTime sentAt = null;
        String sent = message.text(msh.field(7));
        if (!sent.isBlank()) {
            sentAt = parseTimestamp(sent, errors);
        }
        Hl7v2Segment pid = message.segment("PID");
        String patientNo = "";
        String name = "";
        LocalDate birth = null;
        String gender = "";
        if (pid == null) {
            errors.add(new Hl7v2Error("REQUIRED", "PID", 0, "PID 세그먼트가 필요합니다."));
        } else {
            patientNo = message.text(message.component(pid.field(3), 1));
            if (patientNo.isBlank()) {
                errors.add(new Hl7v2Error("REQUIRED", "PID", 3, "환자 번호가 필요합니다."));
            } else if (!patientNo.matches("[0-9A-Za-z\\-]{1,30}")) {
                errors.add(new Hl7v2Error("FORMAT", "PID", 3, "환자 번호 형식이 올바르지 않습니다."));
            }
            name = message.text(message.component(pid.field(5), 1));
            if (name.isBlank()) {
                errors.add(new Hl7v2Error("REQUIRED", "PID", 5, "환자 이름이 필요합니다."));
            } else if (name.length() > 100) {
                errors.add(new Hl7v2Error("LENGTH", "PID", 5, "환자 이름이 너무 깁니다."));
            }
            String birthText = message.text(pid.field(7));
            if (!birthText.isBlank()) {
                birth = parseDate(birthText, errors);
            }
            gender = message.text(pid.field(8));
            if (!gender.isBlank() && !GENDERS.contains(gender)) {
                errors.add(new Hl7v2Error("CODE", "PID", 8, "성별 코드는 M F O U 중 하나여야 합니다."));
            }
        }
        String patientClass = "";
        String location = "";
        String visit = "";
        Hl7v2Segment pv1 = message.segment("PV1");
        if (pv1 != null) {
            patientClass = message.text(pv1.field(2));
            if (!patientClass.isBlank() && !CLASSES.contains(patientClass)) {
                errors.add(new Hl7v2Error("CODE", "PV1", 2, "환자 구분 코드는 I O E 중 하나여야 합니다."));
            }
            location = message.text(pv1.field(3));
            visit = message.text(pv1.field(19));
        }
        if (!errors.isEmpty()) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.INVALID, "메시지 검증에 실패했습니다.", errors, controlId);
        }
        return new Hl7v2AdtData(controlId, event, message.text(msh.field(3)), message.text(msh.field(4)), sentAt,
                patientNo, name, birth, gender.isBlank() ? "U" : gender,
                patientClass.isBlank() ? "O" : patientClass, location, visit);
    }

    private static LocalDateTime parseTimestamp(String text, List<Hl7v2Error> errors) {
        try {
            if (text.length() == 14) {
                return LocalDateTime.parse(text, TS_STRICT);
            }
            if (text.length() == 8) {
                return LocalDate.parse(text, DATE_STRICT).atStartOfDay();
            }
        } catch (DateTimeParseException e) {
            errors.add(new Hl7v2Error("FORMAT", "MSH", 7, "발신 시각 형식이 올바르지 않습니다."));
            return null;
        }
        errors.add(new Hl7v2Error("FORMAT", "MSH", 7, "발신 시각은 8자리 또는 14자리여야 합니다."));
        return null;
    }

    private static LocalDate parseDate(String text, List<Hl7v2Error> errors) {
        try {
            if (text.length() == 8) {
                LocalDate date = LocalDate.parse(text, DateTimeFormatter.ofPattern("uuuuMMdd")
                        .withResolverStyle(java.time.format.ResolverStyle.STRICT));
                if (date.isAfter(LocalDate.now())) {
                    errors.add(new Hl7v2Error("RANGE", "PID", 7, "생년월일이 미래입니다."));
                    return null;
                }
                return date;
            }
        } catch (DateTimeParseException e) {
            errors.add(new Hl7v2Error("FORMAT", "PID", 7, "생년월일 형식이 올바르지 않습니다."));
            return null;
        }
        errors.add(new Hl7v2Error("FORMAT", "PID", 7, "생년월일은 8자리여야 합니다."));
        return null;
    }
}
