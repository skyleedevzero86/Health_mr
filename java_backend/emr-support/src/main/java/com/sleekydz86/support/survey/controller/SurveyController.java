package com.sleekydz86.support.survey.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.survey.dto.SurveyDtos.*;
import com.sleekydz86.support.survey.service.SurveyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;


@Tag(name = "설문")
@RestController
@RequestMapping("/api/surveys")
@RequiredArgsConstructor
public class SurveyController {

    private final SurveyService surveyService;

    @Operation(summary = "설문 목록 조회",
            description = "원무는 SURVEY_MANAGE 권한이 있어야 하고 다른 직군은 SURVEY_VIEW 권한만 있어도 된다. 시스템 관리자는 없어도 된다")
    @GetMapping
    @AuthRole(roles = {"ADMIN", "STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
    public Page<SurveyResponse> list(@AuthUser Long userId,
                                     @RequestParam(required = false) String type,
                                     @RequestParam(required = false) String status,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        return surveyService.list(userId, type, status, page, size);
    }

    @Operation(summary = "설문 만들기",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public ResponseEntity<SurveyResponse> create(@AuthUser Long userId, @RequestBody SaveRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(surveyService.create(userId, request));
    }

    @Operation(summary = "설문 상세 조회",
            description = "원무는 SURVEY_MANAGE 권한이 있어야 하고 다른 직군은 SURVEY_VIEW 권한만 있어도 된다. 시스템 관리자는 없어도 된다")
    @GetMapping("/{surveyId}")
    @AuthRole(roles = {"ADMIN", "STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
    public SurveyDetailResponse get(@AuthUser Long userId, @PathVariable Long surveyId) {
        return surveyService.get(userId, surveyId);
    }

    @Operation(summary = "설문 수정",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PutMapping("/{surveyId}")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public SurveyResponse update(@AuthUser Long userId, @PathVariable Long surveyId, @RequestBody SaveRequest request) {
        return surveyService.update(userId, surveyId, request);
    }

    @Operation(summary = "설문 질문 저장",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PutMapping("/{surveyId}/questions")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public SurveyDetailResponse questions(@AuthUser Long userId, @PathVariable Long surveyId, @RequestBody QuestionsRequest request) {
        return surveyService.replaceQuestions(userId, surveyId, request);
    }

    @Operation(summary = "설문 시작",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{surveyId}/open")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public SurveyResponse open(@AuthUser Long userId, @PathVariable Long surveyId) {
        return surveyService.open(userId, surveyId);
    }

    @Operation(summary = "설문 종료",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{surveyId}/close")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public SurveyResponse close(@AuthUser Long userId, @PathVariable Long surveyId) {
        return surveyService.close(userId, surveyId);
    }

    @Operation(summary = "설문 대상 조회",
            description = "원무는 SURVEY_MANAGE 권한이 있어야 하고 다른 직군은 SURVEY_VIEW 권한만 있어도 된다. 시스템 관리자는 없어도 된다")
    @GetMapping("/{surveyId}/targets")
    @AuthRole(roles = {"ADMIN", "STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
    public Page<TargetResponse> targets(@AuthUser Long userId, @PathVariable Long surveyId,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        return surveyService.targets(userId, surveyId, status, page, size);
    }

    @Operation(summary = "설문 대상 추가",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{surveyId}/targets")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public TargetAddResponse addTargets(@AuthUser Long userId, @PathVariable Long surveyId, @RequestBody TargetsRequest request) {
        return surveyService.addTargets(userId, surveyId, request);
    }

    @Operation(summary = "설문 대상 파일로 올리기",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping(value = "/{surveyId}/targets/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public TargetAddResponse upload(@AuthUser Long userId, @PathVariable Long surveyId, @RequestParam("file") MultipartFile file) {
        return surveyService.upload(userId, surveyId, file);
    }

    @Operation(summary = "설문 대상 삭제",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @DeleteMapping("/{surveyId}/targets/{targetId}")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public ResponseEntity<Void> removeTarget(@AuthUser Long userId, @PathVariable Long surveyId, @PathVariable Long targetId) {
        surveyService.removeTarget(userId, surveyId, targetId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "설문 담당자 배정",
            description = "원무도 SURVEY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PutMapping("/{surveyId}/assignments")
    @AuthRole(roles = {"ADMIN", "STAFF"}, permissions = {"SURVEY_MANAGE"})
    public AssignResponse assign(@AuthUser Long userId, @PathVariable Long surveyId, @RequestBody AssignRequest request) {
        return surveyService.assign(userId, surveyId, request);
    }

    @Operation(summary = "설문 결과 조회",
            description = "원무는 SURVEY_MANAGE 권한이 있어야 하고 다른 직군은 SURVEY_VIEW 권한만 있어도 된다. 시스템 관리자는 없어도 된다")
    @GetMapping("/{surveyId}/results")
    @AuthRole(roles = {"ADMIN", "STAFF"}, anyPermissions = {"SURVEY_VIEW", "SURVEY_MANAGE"})
    public ResultResponse results(@AuthUser Long userId, @PathVariable Long surveyId) {
        return surveyService.results(userId, surveyId);
    }

    @Operation(summary = "내가 맡은 설문 조회")
    @GetMapping("/mine")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public Page<MyTargetResponse> mine(@AuthUser Long userId,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return surveyService.myTargets(userId, page, size);
    }

    @Operation(summary = "설문 답변 화면 조회")
    @GetMapping("/mine/{targetId}")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public SurveyDetailResponse answerForm(@AuthUser Long userId, @PathVariable Long targetId) {
        return surveyService.answerForm(userId, targetId);
    }

    @Operation(summary = "설문 답변 저장")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @PostMapping("/mine/{targetId}/answer")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> answer(@AuthUser Long userId, @PathVariable Long targetId, @RequestBody AnswerRequest request) {
        surveyService.answer(userId, targetId, request);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "설문 응답 거부 처리")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @PostMapping("/mine/{targetId}/refuse")
    @AuthRole(roles = {"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> refuse(@AuthUser Long userId, @PathVariable Long targetId) {
        surveyService.refuse(userId, targetId);
        return ResponseEntity.noContent().build();
    }
}
