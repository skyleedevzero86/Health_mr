package com.sleekydz86.emrclinical.checkin.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.emrclinical.checkin.dto.DoctorNurseRequest;
import com.sleekydz86.emrclinical.checkin.dto.DoctorNurseResponse;
import com.sleekydz86.emrclinical.checkin.service.DoctorNurseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/check-in/my-nurses")
@RequiredArgsConstructor
public class DoctorNurseController {

    private final DoctorNurseService doctorNurseService;

    @GetMapping
    @AuthRole({ "DOCTOR" })
    public ResponseEntity<DoctorNurseResponse> getMyNurses(@AuthUser Long userId) {
        return ResponseEntity.ok(doctorNurseService.find(userId));
    }

    @PutMapping
    @AuthRole({ "DOCTOR" })
    public ResponseEntity<Void> replaceMyNurses(@AuthUser Long userId, @Valid @RequestBody DoctorNurseRequest request) {
        doctorNurseService.replace(userId, request.nurseIds());
        return ResponseEntity.noContent().build();
    }
}
