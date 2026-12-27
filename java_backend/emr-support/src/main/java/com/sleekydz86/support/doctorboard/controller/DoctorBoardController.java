package com.sleekydz86.support.doctorboard.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.doctorboard.dto.DoctorBoardResponse;
import com.sleekydz86.support.doctorboard.service.DoctorBoardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "진료 전광판")
@RestController
@RequestMapping("/api/doctor-board")
@RequiredArgsConstructor
public class DoctorBoardController {

    private final DoctorBoardService doctorBoardService;

    @Operation(summary = "진료 전광판 조회",
            description = "의사별 대기 환자와 진료 상태 그리고 검사 종류별 오늘 검사 대기를 보여 준다. 환자가 진료의 환자와 다른 검사 기록은 세지 않는다")
    @GetMapping
    @AuthRole({"STAFF", "DOCTOR", "NURSE"})
    public ResponseEntity<DoctorBoardResponse> getBoard(@AuthUser Long userId) {
        return ResponseEntity.ok(doctorBoardService.getBoard(userId));
    }
}
