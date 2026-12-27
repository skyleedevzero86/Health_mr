package com.sleekydz86.core.file.document;

import java.util.Map;
import java.util.stream.Collectors;

public record ListDocumentRequest(Long userId, DocumentFormat format, DocumentPeriod period, Map<String, ?> filters,
                                  String status, String reason) {

    String auditTarget() {
        String used = filters.entrySet().stream()
                .filter(filter -> filter.getValue() != null)
                .sorted(Map.Entry.comparingByKey())
                .map(filter -> ":" + filter.getKey() + ":" + filter.getValue())
                .collect(Collectors.joining());
        return "export:" + format.extension() + ":date-range:" + period.start() + "~" + period.end() + used;
    }

    String condition() {
        Object patientNo = filters.get("patientNo");
        return "조회 기간: " + period.start() + " ~ " + period.end()
                + "      환자번호: " + (patientNo == null ? "전체" : patientNo)
                + "      상태: " + status;
    }
}
