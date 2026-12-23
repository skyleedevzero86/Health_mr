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

@Entity(name = "SurveyQuestion")
@Table(name = "survey_question", uniqueConstraints = @UniqueConstraint(
        name = "uk_survey_question_order", columnNames = {"survey_id", "sort_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SurveyQuestionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "question_id")
    private Long questionId;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "sort_no", nullable = false)
    private Integer sortNo;

    @Column(name = "question_type", nullable = false, length = 10)
    private String questionType;

    @Column(name = "content", nullable = false, length = 500)
    private String content;

    @Column(name = "required", nullable = false)
    private Boolean required;

    @Builder
    private SurveyQuestionEntity(Long surveyId,
                  String inttCd,
                  Integer sortNo,
                  String questionType,
                  String content,
                  Boolean required) {
        this.surveyId = surveyId;
        this.inttCd = inttCd;
        this.sortNo = sortNo;
        this.questionType = questionType;
        this.content = content;
        this.required = required;
    }
}
