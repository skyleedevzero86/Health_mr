package com.sleekydz86.care.consent.dto;

import com.sleekydz86.care.consent.entity.ConsentTemplateEntity;

import java.time.LocalDateTime;
import java.util.List;

public record TemplateResponse(Long templateId, String code, int version, String title, String bodyText,
                               List<SectionDef> sections, List<CheckDef> checks, String status,
                               LocalDateTime createdAt, LocalDateTime publishedAt, LocalDateTime retiredAt) {

    public static TemplateResponse of(ConsentTemplateEntity template, List<SectionDef> sections,
                                      List<CheckDef> checks) {
        return new TemplateResponse(template.getTemplateId(), template.getTemplateCode(), template.getVersionNo(),
                template.getTitle(), template.getBodyText(), sections, checks, template.getStatus().name(),
                template.getCreatedAt(), template.getPublishedAt(), template.getRetiredAt());
    }
}
