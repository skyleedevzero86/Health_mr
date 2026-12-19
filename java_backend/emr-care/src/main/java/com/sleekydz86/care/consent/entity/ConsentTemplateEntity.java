package com.sleekydz86.care.consent.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "ConsentTemplate")
@Table(name = "consent_templates",
        uniqueConstraints = @UniqueConstraint(name = "uk_consent_template_code_version",
                columnNames = {"template_code", "version_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConsentTemplateEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "template_id")
    private Long templateId;

    @Column(name = "template_code", nullable = false, length = 40)
    private String templateCode;

    @Column(name = "version_no", nullable = false)
    private int versionNo;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "body_text", nullable = false, columnDefinition = "TEXT")
    private String bodyText;

    @Column(name = "sections_json", nullable = false, columnDefinition = "TEXT")
    private String sectionsJson;

    @Column(name = "checks_json", nullable = false, columnDefinition = "TEXT")
    private String checksJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ConsentTemplateStatus status;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "retired_at")
    private LocalDateTime retiredAt;

    public static ConsentTemplateEntity draft(String templateCode, int versionNo, String title, String bodyText,
                                              String sectionsJson, String checksJson, Long createdBy) {
        ConsentTemplateEntity template = new ConsentTemplateEntity();
        template.templateCode = templateCode;
        template.versionNo = versionNo;
        template.title = title;
        template.bodyText = bodyText;
        template.sectionsJson = sectionsJson;
        template.checksJson = checksJson;
        template.status = ConsentTemplateStatus.DRAFT;
        template.createdBy = createdBy;
        template.createdAt = LocalDateTime.now();
        return template;
    }
}
