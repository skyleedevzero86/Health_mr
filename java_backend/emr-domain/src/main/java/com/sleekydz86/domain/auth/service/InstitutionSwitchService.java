package com.sleekydz86.domain.auth.service;

import com.sleekydz86.core.security.jwt.TokenBlacklistService;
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
        requireOwnRefreshToken(actorId, refreshToken);

        String previous = TenantContext.getTenantId();
        auditService.logAuditRequired(actorId, "SWITCH", "AdminInstitution", target,
                previous == null ? Map.of() : Map.of("institution", previous),
                Map.of("institution", target), ipAddress, userAgent);

        if (!actorId.equals(refreshTokenService.consumeRefreshToken(refreshToken))) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }
        tokenBlacklistService.blacklistToken(accessToken);
        var tokens = jwtUtil.generateTokens(admin, target);
        TokenResponse response = TokenResponse.of(
                tokens.getAccessToken().getValue(), tokens.getRefreshToken().getValue());
        refreshTokenService.saveRefreshToken(actorId, response.refreshToken());
        return response;
    }

    private void requireOwnRefreshToken(Long actorId, String refreshToken) {
        Long owner;
        try {
            var parsed = jwtUtil.parseRefreshToken(refreshToken);
            owner = parsed.getUserId();
            if (tokenBlacklistService.isUserTokenRevoked(owner, parsed.getIssuedAt())) {
                throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
            }
        } catch (UnauthorizedException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }
        if (!actorId.equals(owner)) {
            throw new UnauthorizedException(INVALID_REFRESH_TOKEN);
        }
    }
}
