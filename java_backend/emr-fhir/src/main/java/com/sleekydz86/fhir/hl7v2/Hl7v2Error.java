package com.sleekydz86.fhir.hl7v2;

public record Hl7v2Error(String code, String segment, int field, String message) {
}
