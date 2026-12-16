package com.sleekydz86.fhir.hl7v2;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class Hl7v2Ack {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private Hl7v2Ack() {
    }

    public static String accept(String originalControlId, String ackControlId, LocalDateTime now) {
        return build("AA", originalControlId, ackControlId, "", now);
    }

    public static String forFailure(Hl7v2Exception failure, String ackControlId, LocalDateTime now) {
        String code = failure.getKind() == Hl7v2Exception.Kind.INVALID ? "AE" : "AR";
        StringBuilder text = new StringBuilder();
        for (Hl7v2Error error : failure.getErrors()) {
            if (text.length() > 0) {
                text.append("; ");
            }
            text.append(error.segment()).append('-').append(error.field()).append(' ').append(error.code());
        }
        String original = failure.getControlId() == null ? "" : failure.getControlId();
        return build(code, original, ackControlId, text.toString(), now);
    }

    private static String build(String code, String originalControlId, String ackControlId, String text,
                                LocalDateTime now) {
        Hl7v2Writer writer = new Hl7v2Writer();
        writer.msh(new String[]{Hl7v2AdtCodec.FACILITY_ID, "", "", "", now.format(TS), "", "ACK",
                Hl7v2Writer.escape(ackControlId), "P", Hl7v2AdtCodec.VERSION});
        writer.segment("MSA", code, Hl7v2Writer.escape(originalControlId), Hl7v2Writer.escape(text));
        return writer.build();
    }
}
