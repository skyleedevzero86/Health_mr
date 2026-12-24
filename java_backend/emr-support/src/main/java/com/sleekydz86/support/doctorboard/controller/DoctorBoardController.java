package com.sleekydz86.support.doctorboard.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.support.doctorboard.dto.DoctorBoardResponse;
import com.sleekydz86.support.doctorboard.service.DoctorBoardService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/doctor-board")
@RequiredArgsConstructor
public class DoctorBoardController {

    private final DoctorBoardService doctorBoardService;

    @GetMapping
    @AuthRole({"STAFF", "DOCTOR", "NURSE"})
    public ResponseEntity<DoctorBoardResponse> getBoard(@AuthUser Long userId) {
        return ResponseEntity.ok(doctorBoardService.getBoard(userId));
    }
}
