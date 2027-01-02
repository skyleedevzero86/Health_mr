package com.sleekydz86.fhir.hl7v2;

public interface Hl7v2AcceptedHandler {

    void accepted(Long messageId, Hl7v2AdtData data, Hl7v2Message message);

    boolean acceptedElsewhere(Long messageId);
}
