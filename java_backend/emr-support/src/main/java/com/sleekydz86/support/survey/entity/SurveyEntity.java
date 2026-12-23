package com.sleekydz86.support.survey.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity(name = "Survey")
@Table(name = "survey")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SurveyEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "survey_id")
    private Long surveyId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "survey_type", nullable = false, length = 10)
    private String surveyType;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Builder
    private SurveyEntity(String inttCd,
                  String surveyType,
                  String title,
                  String description,
                  LocalDate startDate,
                  LocalDate endDate,
                  String status,
                  Long createdBy,
                  LocalDateTime createdAt,
                  LocalDateTime updatedAt) {
        this.inttCd = inttCd;
        this.surveyType = surveyType;
        this.title = title;
        this.description = description;
        this.startDate = startDate;
        this.endDate = endDate;
        this.status = status;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public void revise(String title, String description, LocalDate startDate, LocalDate endDate, LocalDateTime now) {
        requireStatus("DRAFT", "작성 중인 설문만 수정할 수 있습니다.");
        this.title = title;
        this.description = description;
        this.startDate = startDate;
        this.endDate = endDate;
        this.updatedAt = now;
    }

    public void open(LocalDateTime now) {
        requireStatus("DRAFT", "작성 중인 설문만 진행할 수 있습니다.");
        this.status = "OPEN";
        this.updatedAt = now;
    }

    public void close(LocalDateTime now) {
        requireStatus("OPEN", "진행 중인 설문만 종료할 수 있습니다.");
        this.status = "CLOSED";
        this.updatedAt = now;
    }

    public void requireStatus(String expected, String message) {
        if (!expected.equals(status)) {
            throw new com.sleekydz86.core.common.exception.custom.BusinessException(message);
        }
    }

    public boolean acceptsAnswerOn(LocalDate day) {
        return "OPEN".equals(status) && !day.isBefore(startDate) && !day.isAfter(endDate);
    }
}
