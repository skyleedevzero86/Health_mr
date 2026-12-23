package com.sleekydz86.support.survey.entity;

import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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

@Entity(name = "SurveyAnswer")
@Table(name = "survey_answer", uniqueConstraints = @UniqueConstraint(
        name = "uk_survey_answer", columnNames = {"target_id", "question_id", "choice_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SurveyAnswerEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "answer_id")
    private Long answerId;

    @Column(name = "target_id", nullable = false)
    private Long targetId;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    @Column(name = "question_id", nullable = false)
    private Long questionId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "choice_no", nullable = false)
    private Integer choiceNo;

    @Column(name = "scale_value")
    private Integer scaleValue;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "text_value", columnDefinition = "TEXT")
    private String textValue;

    @Builder
    private SurveyAnswerEntity(Long targetId,
                  Long surveyId,
                  Long questionId,
                  String inttCd,
                  Integer choiceNo,
                  Integer scaleValue,
                  String textValue) {
        this.targetId = targetId;
        this.surveyId = surveyId;
        this.questionId = questionId;
        this.inttCd = inttCd;
        this.choiceNo = choiceNo;
        this.scaleValue = scaleValue;
        this.textValue = textValue;
    }
}
