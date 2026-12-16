package com.sleekydz86.fhir.hl7v2.mllp;

import java.io.IOException;

public class MllpProtocolException extends IOException {

    public MllpProtocolException(String message) {
        super(message);
    }
}
