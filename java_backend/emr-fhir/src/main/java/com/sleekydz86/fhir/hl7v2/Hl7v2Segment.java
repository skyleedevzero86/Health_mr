package com.sleekydz86.fhir.hl7v2;

import java.util.List;

public record Hl7v2Segment(String name, List<String> fields) {

    public String field(int number) {
        if (number < 1 || number > fields.size()) {
            return "";
        }
        return fields.get(number - 1);
    }
}
