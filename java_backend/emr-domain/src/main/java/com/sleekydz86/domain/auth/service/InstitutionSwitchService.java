package com.sleekydz86.domain.auth.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import com.sleekydz86.core.security.jwt.ErrorCode;
import com.sleekydz86.core.security.jwt.CustomAuthenticationException;
import com.sleekydz86.core.security.jwt.valueobject.LoginSession;
import com.sleekydz86.core.security.jwt.TokenBlacklistService;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.UnauthorizedException;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.auth.dto.TokenResponse;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class InstitutionSwitchService {

    private static final String INVALID_REFRESH_TOKEN = "유효하지 않은 리프레시 토큰입니다.";

    private final UserRepository userRepository;
    private final InstitutionService institutionService;
    private final AuditService auditService;
    private final RefreshTokenService refreshTokenService;
    private final TokenBlacklistService tokenBlacklistService;
    private final JwtUtil jwtUtil;

    @Transactional
    public TokenResponse switchTo(Long actorId, String institutionCode, String accessToken, String refreshToken,
                                  String ipAddress, String userAgent) {
        UserEntity admin = userRepository.findById(actorId)
                .filter(UserEntity::isAdmin)
                .filter(UserEntity::canLogin)
                .orElseThrow(() -> new ForbiddenException("시스템 관리자만 병원을 전환할 수 있습니다."));
        String target = institutionCode.trim();
        if (!institutionService.existsActiveByCode(target)) {
            throw new NotFoundException("존재하지 않거나 비활성화된 기관입니다.");
        }
        LoginSession session = requireOwnRefreshToken(actorId, refreshToken);

        String previous = TenantContext.getTenantId();
        auditService.logAuditRequired(actorId, "SWITCH", "AdminInstitution", target,
                previous == null ? Map.of() : Map.of("institution", previous),
                Map.of("institution", target), ipAddress, userAgent);

        if (!actorId.equals(consume(refreshToken))) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }
        tokenBlacklistService.revokeSession(actorId, jwtUtil.parseAccessToken(accessToken).getSessionId());
        var tokens = jwtUtil.generateTokens(admin, target, session.withNewId());
        TokenResponse response = TokenResponse.of(
                tokens.getAccessToken().getValue(), tokens.getRefreshToken().getValue());
        refreshTokenService.saveRefreshToken(actorId, response.refreshToken());
        return response;
    }

    private Long consume(String refreshToken) {
        try {
            return refreshTokenService.consumeRefreshToken(refreshToken);
        } catch (DataAccessException error) {
            log.error("갱신 토큰을 Redis 에서 확인하지 못해 병원을 바꾸지 않습니다. 원인 종류: {}", error.getClass().getSimpleName());
            throw new CustomAuthenticationException(ErrorCode.TOKEN_CHECK_UNAVAILABLE);
        }
    }

    private LoginSession requireOwnRefreshToken(Long actorId, String refreshToken) {
        RefreshToken parsed;
        try {
            parsed = jwtUtil.parseRefreshToken(refreshToken);
        } catch (RuntimeException error) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }
        if (!actorId.equals(parsed.getUserId()) || tokenBlacklistService.isRefreshRevoked(parsed)) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }
        return parsed.getSession();
    }
}
