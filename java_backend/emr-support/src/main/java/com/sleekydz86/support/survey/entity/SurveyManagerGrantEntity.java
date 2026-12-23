package com.sleekydz86.support.survey.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "SurveyManagerGrant")
@Table(name = "survey_manager_grant", uniqueConstraints = @UniqueConstraint(
        name = "uk_survey_manager_active", columnNames = {"intt_cd", "user_id", "active_marker"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SurveyManagerGrantEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "grant_id")
    private Long grantId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "active_marker")
    private Integer activeMarker;

    @Column(name = "granted_by", nullable = false)
    private Long grantedBy;

    @Column(name = "reason", nullable = false, length = 200)
    private String reason;

    @Column(name = "granted_at", nullable = false)
    private LocalDateTime grantedAt;

    @Column(name = "revoked_by")
    private Long revokedBy;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;
}
