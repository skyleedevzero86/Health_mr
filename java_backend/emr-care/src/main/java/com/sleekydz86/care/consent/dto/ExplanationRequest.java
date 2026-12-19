package com.sleekydz86.care.consent.dto;

import java.util.List;
import java.util.Map;

public record ExplanationRequest(Map<String, String> fields, List<StaffEntry> staff) {
}
