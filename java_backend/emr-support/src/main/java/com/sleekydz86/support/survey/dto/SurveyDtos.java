package com.sleekydz86.support.survey.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class SurveyDtos {

    private SurveyDtos() {
    }

    public record SaveRequest(String surveyType, String title, String description, LocalDate startDate, LocalDate endDate) {
    }

    public record QuestionRequest(String questionType, String content, Boolean required, List<String> choices) {
    }

    public record QuestionsRequest(List<QuestionRequest> questions) {
    }

    public record TargetsRequest(List<Long> targetRefs) {
    }

    public record AssignRequest(List<Long> targetIds, Long assigneeUserId) {
    }

    public record AnswerItem(Long questionId, List<Integer> choices, Integer scale, String text) {
    }

    public record AnswerRequest(List<AnswerItem> answers) {
    }

    public record SurveyResponse(Long surveyId, String surveyType, String title, String description,
                                 LocalDate startDate, LocalDate endDate, String status,
                                 long targetCount, long answeredCount) {
    }

    public record ChoiceResponse(int choiceNo, String content) {
    }

    public record QuestionResponse(Long questionId, int sortNo, String questionType, String content,
                                   boolean required, List<ChoiceResponse> choices) {
    }

    public record SurveyDetailResponse(SurveyResponse survey, List<QuestionResponse> questions) {
    }

    public record TargetResponse(Long targetId, Long targetRef, String displayName, String status,
                                 Long assigneeUserId, String assigneeName, LocalDateTime answeredAt) {
    }

    public record RejectedTarget(String value, String reason) {
    }

    public record TargetAddResponse(int added, int duplicated, List<RejectedTarget> rejected) {
    }

    public record AssignResponse(int assigned, int skipped) {
    }

    public record MyTargetResponse(Long targetId, Long surveyId, String surveyType, String title,
                                   LocalDate endDate, String displayName) {
    }

    public record ChoiceResult(int choiceNo, String content, long count) {
    }

    public record QuestionResult(Long questionId, String questionType, String content, boolean masked,
                                 long respondents, Double average, List<ChoiceResult> distribution) {
    }

    public record ResultResponse(long targetCount, long answeredCount, long refusedCount, int minimumRespondents,
                                 boolean masked, List<QuestionResult> questions) {
    }
}
