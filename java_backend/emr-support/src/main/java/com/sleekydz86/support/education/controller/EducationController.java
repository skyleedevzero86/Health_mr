package com.sleekydz86.support.education.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.education.dto.EducationDtos.CourseRequest;
import com.sleekydz86.support.education.dto.EducationDtos.CourseResponse;
import com.sleekydz86.support.education.dto.EducationDtos.RecordResponse;
import com.sleekydz86.support.education.dto.EducationDtos.RejectRequest;
import com.sleekydz86.support.education.dto.EducationDtos.SubmitRequest;
import com.sleekydz86.support.education.service.EducationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/education")
@RequiredArgsConstructor
public class EducationController {

    private final EducationService educationService;

    @GetMapping("/courses")
    @AuthRole
    public ResponseEntity<List<CourseResponse>> courses() {
        return ResponseEntity.ok(educationService.listCourses());
    }

    @PostMapping("/courses")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<CourseResponse> createCourse(@AuthUser Long userId, @RequestBody CourseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(educationService.createCourse(userId, request));
    }

    @GetMapping("/records/my")
    @AuthRole
    public ResponseEntity<List<RecordResponse>> mine(@AuthUser Long userId) {
        return ResponseEntity.ok(educationService.listMine(userId));
    }

    @PostMapping("/records")
    @AuthRole
    public ResponseEntity<RecordResponse> submit(@AuthUser Long userId, @RequestBody SubmitRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(educationService.submit(userId, request));
    }

    @GetMapping("/records/pending")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<List<RecordResponse>> pending(@AuthUser Long userId) {
        return ResponseEntity.ok(educationService.listPending(userId));
    }

    @PutMapping("/records/{recordId}/confirm")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> confirm(@AuthUser Long userId, @PathVariable Long recordId) {
        educationService.confirm(userId, recordId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/records/{recordId}/reject")
    @AuthRole(roles = {"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS"})
    public ResponseEntity<Void> reject(@AuthUser Long userId, @PathVariable Long recordId, @RequestBody RejectRequest request) {
        educationService.reject(userId, recordId, request == null ? null : request.reason());
        return ResponseEntity.noContent().build();
    }
}
