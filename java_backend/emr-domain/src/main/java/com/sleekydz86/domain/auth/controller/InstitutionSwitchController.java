package com.sleekydz86.domain.auth.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.domain.auth.dto.InstitutionSwitchRequest;
import com.sleekydz86.domain.auth.dto.TokenResponse;
import com.sleekydz86.domain.auth.service.InstitutionSwitchService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/institution-selection")
@RequiredArgsConstructor
public class InstitutionSwitchController {

    private final InstitutionSwitchService switchService;
    private final JwtUtil jwtUtil;

    @PostMapping
    @AuthRole(roles = {"ADMIN"})
    public ResponseEntity<TokenResponse> switchInstitution(@AuthUser Long actorId,
                                                           @Valid @RequestBody InstitutionSwitchRequest request,
                                                           HttpServletRequest httpRequest) {
        String accessToken = jwtUtil.resolveToken(httpRequest.getHeader(HttpHeaders.AUTHORIZATION));
        return ResponseEntity.ok(switchService.switchTo(actorId, request.institutionCode(), accessToken,
                request.refreshToken(), httpRequest.getRemoteAddr(), httpRequest.getHeader(HttpHeaders.USER_AGENT)));
    }
}
