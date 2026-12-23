package com.sleekydz86.support.survey.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Entity(name = "SurveyTarget")
@Table(name = "survey_target", uniqueConstraints = @UniqueConstraint(
        name = "uk_survey_target", columnNames = {"survey_id", "target_ref"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SurveyTargetEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "target_id")
    private Long targetId;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "target_ref", nullable = false)
    private Long targetRef;

    @Column(name = "assignee_user_id")
    private Long assigneeUserId;

    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "answered_at")
    private LocalDateTime answeredAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Builder
    private SurveyTargetEntity(Long surveyId,
                  String inttCd,
                  Long targetRef,
                  Long assigneeUserId,
                  String status,
                  LocalDateTime answeredAt,
                  LocalDateTime createdAt) {
        this.surveyId = surveyId;
        this.inttCd = inttCd;
        this.targetRef = targetRef;
        this.assigneeUserId = assigneeUserId;
        this.status = status;
        this.answeredAt = answeredAt;
        this.createdAt = createdAt;
    }
}
