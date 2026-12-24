package com.sleekydz86.support.education.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.education.dto.EducationDtos.CourseRequest;
import com.sleekydz86.support.education.dto.EducationDtos.CourseResponse;
import com.sleekydz86.support.education.dto.EducationDtos.RecordResponse;
import com.sleekydz86.support.education.dto.EducationDtos.RejectRequest;
import com.sleekydz86.support.education.dto.EducationDtos.SubmitRequest;
import com.sleekydz86.support.education.service.EducationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "직원 교육")
@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationController {

    private final EducationService educationService;

    @Operation(summary = "교육 과정 목록 조회")
    @GetMapping("/courses")
    @AuthRole
    public ResponseEntity<List<CourseResponse>> courses() {
        return ResponseEntity.ok(educationService.listCourses());
    }

    @Operation(summary = "교육 과정 등록",
            description = "직군과 관계없이 EDUCATION_COURSE_CREATE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/courses")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<CourseResponse> createCourse(@AuthUser Long userId, @RequestBody CourseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(educationService.createCourse(userId, request));
    }

    @Operation(summary = "내 교육 이수 조회")
    @GetMapping("/records/my")
    @AuthRole
    public ResponseEntity<List<RecordResponse>> mine(@AuthUser Long userId) {
        return ResponseEntity.ok(educationService.listMine(userId));
    }

    @Operation(summary = "교육 이수 제출")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/records")
    @AuthRole
    public ResponseEntity<RecordResponse> submit(@AuthUser Long userId, @RequestBody SubmitRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(educationService.submit(userId, request));
    }

    @Operation(summary = "확인을 기다리는 교육 이수 조회",
            description = "직군과 관계없이 EDUCATION_CONFIRM 이나 EDUCATION_REJECT 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @GetMapping("/records/pending")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<List<RecordResponse>> pending(@AuthUser Long userId) {
        return ResponseEntity.ok(educationService.listPending(userId));
    }

    @Operation(summary = "교육 이수 확인",
            description = "직군과 관계없이 EDUCATION_CONFIRM 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @PutMapping("/records/{recordId}/confirm")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> confirm(@AuthUser Long userId, @PathVariable Long recordId) {
        educationService.confirm(userId, recordId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "교육 이수 거절",
            description = "직군과 관계없이 EDUCATION_REJECT 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @PutMapping("/records/{recordId}/reject")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> reject(@AuthUser Long userId, @PathVariable Long recordId, @RequestBody RejectRequest request) {
        educationService.reject(userId, recordId, request == null ? null : request.reason());
        return ResponseEntity.noContent().build();
    }
}
