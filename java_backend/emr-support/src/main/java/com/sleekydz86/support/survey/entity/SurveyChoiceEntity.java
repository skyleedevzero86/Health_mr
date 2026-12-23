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

@Entity(name = "SurveyChoice")
@Table(name = "survey_choice", uniqueConstraints = @UniqueConstraint(
        name = "uk_survey_choice_order", columnNames = {"question_id", "sort_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SurveyChoiceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "choice_id")
    private Long choiceId;

    @Column(name = "question_id", nullable = false)
    private Long questionId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "sort_no", nullable = false)
    private Integer sortNo;

    @Column(name = "content", nullable = false, length = 200)
    private String content;

    @Builder
    private SurveyChoiceEntity(Long questionId,
                  String inttCd,
                  Integer sortNo,
                  String content) {
        this.questionId = questionId;
        this.inttCd = inttCd;
        this.sortNo = sortNo;
        this.content = content;
    }
}
