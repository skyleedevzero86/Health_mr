package com.sleekydz86.care.consent.dto;

import java.util.List;

public record TemplateRequest(String code, String title, String bodyText, List<SectionDef> sections,
                              List<CheckDef> checks) {
}
