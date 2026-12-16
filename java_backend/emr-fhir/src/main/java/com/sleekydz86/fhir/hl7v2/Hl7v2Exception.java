package com.sleekydz86.fhir.hl7v2;

import java.util.List;

public class Hl7v2Exception extends RuntimeException {

    public enum Kind {
        MALFORMED,
        UNSUPPORTED,
        INVALID
    }

    private final Kind kind;
    private final transient List<Hl7v2Error> errors;
    private final String controlId;

    public Hl7v2Exception(Kind kind, String message) {
        this(kind, message, List.of(new Hl7v2Error(kind.name(), "", 0, message)), null);
    }

    public Hl7v2Exception(Kind kind, String message, List<Hl7v2Error> errors, String controlId) {
        super(message);
        this.kind = kind;
        this.errors = List.copyOf(errors);
        this.controlId = controlId;
    }

    public Kind getKind() {
        return kind;
    }

    public List<Hl7v2Error> getErrors() {
        return errors;
    }

    public String getControlId() {
        return controlId;
    }
}
