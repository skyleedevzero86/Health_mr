package com.sleekydz86.support.survey.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.survey.dto.SurveyDtos.*;
import com.sleekydz86.support.survey.service.SurveyService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;


@RestController
@RequestMapping("/api/surveys")
@RequiredArgsConstructor
public class SurveyController {

    private final SurveyService surveyService;

    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
    public Page<SurveyResponse> list(@AuthUser Long userId,
                                     @RequestParam(required = false) String type,
                                     @RequestParam(required = false) String status,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        return surveyService.list(userId, type, status, page, size);
    }

    @PostMapping
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public ResponseEntity<SurveyResponse> create(@AuthUser Long userId, @RequestBody SaveRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(surveyService.create(userId, request));
    }

    @GetMapping("/{surveyId}")
    @AuthRole(roles = {"ADMIN", "STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
    public SurveyDetailResponse get(@AuthUser Long userId, @PathVariable Long surveyId) {
        return surveyService.get(userId, surveyId);
    }

    @PutMapping("/{surveyId}")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public SurveyResponse update(@AuthUser Long userId, @PathVariable Long surveyId, @RequestBody SaveRequest request) {
        return surveyService.update(userId, surveyId, request);
    }

    @PutMapping("/{surveyId}/questions")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public SurveyDetailResponse questions(@AuthUser Long userId, @PathVariable Long surveyId, @RequestBody QuestionsRequest request) {
        return surveyService.replaceQuestions(userId, surveyId, request);
    }

    @PostMapping("/{surveyId}/open")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public SurveyResponse open(@AuthUser Long userId, @PathVariable Long surveyId) {
        return surveyService.open(userId, surveyId);
    }

    @PostMapping("/{surveyId}/close")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public SurveyResponse close(@AuthUser Long userId, @PathVariable Long surveyId) {
        return surveyService.close(userId, surveyId);
    }

    @GetMapping("/{surveyId}/targets")
    @AuthRole(roles = {"ADMIN", "STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
    public Page<TargetResponse> targets(@AuthUser Long userId, @PathVariable Long surveyId,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        return surveyService.targets(userId, surveyId, status, page, size);
    }

    @PostMapping("/{surveyId}/targets")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public TargetAddResponse addTargets(@AuthUser Long userId, @PathVariable Long surveyId, @RequestBody TargetsRequest request) {
        return surveyService.addTargets(userId, surveyId, request);
    }

    @PostMapping(value = "/{surveyId}/targets/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public TargetAddResponse upload(@AuthUser Long userId, @PathVariable Long surveyId, @RequestParam("file") MultipartFile file) {
        return surveyService.upload(userId, surveyId, file);
    }

    @DeleteMapping("/{surveyId}/targets/{targetId}")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public ResponseEntity<Void> removeTarget(@AuthUser Long userId, @PathVariable Long surveyId, @PathVariable Long targetId) {
        surveyService.removeTarget(userId, surveyId, targetId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{surveyId}/assignments")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public AssignResponse assign(@AuthUser Long userId, @PathVariable Long surveyId, @RequestBody AssignRequest request) {
        return surveyService.assign(userId, surveyId, request);
    }

    @GetMapping("/{surveyId}/results")
    @AuthRole(roles = {"ADMIN", "STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
    public ResultResponse results(@AuthUser Long userId, @PathVariable Long surveyId) {
        return surveyService.results(userId, surveyId);
    }

    @GetMapping("/mine")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public Page<MyTargetResponse> mine(@AuthUser Long userId,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return surveyService.myTargets(userId, page, size);
    }

    @GetMapping("/mine/{targetId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public SurveyDetailResponse answerForm(@AuthUser Long userId, @PathVariable Long targetId) {
        return surveyService.answerForm(userId, targetId);
    }

    @PostMapping("/mine/{targetId}/answer")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> answer(@AuthUser Long userId, @PathVariable Long targetId, @RequestBody AnswerRequest request) {
        surveyService.answer(userId, targetId, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mine/{targetId}/refuse")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> refuse(@AuthUser Long userId, @PathVariable Long targetId) {
        surveyService.refuse(userId, targetId);
        return ResponseEntity.noContent().build();
    }
}
