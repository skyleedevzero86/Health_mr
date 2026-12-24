package com.sleekydz86.emrclinical.checkin.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.emrclinical.checkin.dto.DoctorNurseRequest;
import com.sleekydz86.emrclinical.checkin.dto.DoctorNurseResponse;
import com.sleekydz86.emrclinical.checkin.service.DoctorNurseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Tag(name = "담당 간호사")
@RestController
@RequestMapping("/api/check-in/my-nurses")
@RequiredArgsConstructor
public class DoctorNurseController {

    private final DoctorNurseService doctorNurseService;

    @Operation(summary = "내 담당 간호사 조회")
    @GetMapping
    @AuthRole({ "DOCTOR" })
    public ResponseEntity<DoctorNurseResponse> getMyNurses(@AuthUser Long userId) {
        return ResponseEntity.ok(doctorNurseService.find(userId));
    }

    @Operation(summary = "내 담당 간호사 바꾸기")
    @ApiResponse(responseCode = "204", description = "처리됨. 돌려주는 내용 없음", useReturnTypeSchema = true)
    @PutMapping
    @AuthRole({ "DOCTOR" })
    public ResponseEntity<Void> replaceMyNurses(@AuthUser Long userId, @Valid @RequestBody DoctorNurseRequest request) {
        doctorNurseService.replace(userId, request.nurseIds());
        return ResponseEntity.noContent().build();
    }
}
