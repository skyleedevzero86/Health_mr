package com.sleekydz86.core.security.jwt;

import com.sleekydz86.core.security.jwt.valueobject.AccessToken;
import com.sleekydz86.core.tenant.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final JwtUtil jwtUtil;
    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    private final TokenBlacklistService tokenBlacklistService;
    private final TenantResolver tenantResolver;

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String ROLE_PREFIX = "ROLE_";
    private static final String ADMIN_ROLE = "ADMIN";
    private static final String LOGOUT_PATH = "/api/auth/logout";

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            TenantContext.clear();

            String token = jwtUtil.resolveToken(request.getHeader(AUTHORIZATION_HEADER));

            if (StringUtils.hasText(token)) {
                authenticateOrRefuse(token);
            }

            filterChain.doFilter(request, response);

        } catch (CustomAuthenticationException e) {
            log.error("JWT 인증 실패: {}", e.getMessage());
            jwtAuthenticationEntryPoint.commence(request, response, e);
        } finally {
            TenantContext.clear();
            finishFailedLogoutLater(request, response);
        }
    }

    private void finishFailedLogoutLater(HttpServletRequest request, HttpServletResponse response) {
        if (response.getStatus() < HttpServletResponse.SC_INTERNAL_SERVER_ERROR
                || !"POST".equals(request.getMethod()) || !LOGOUT_PATH.equals(request.getRequestURI())) {
            return;
        }
        try {
            String token = jwtUtil.resolveToken(request.getHeader(AUTHORIZATION_HEADER));
            if (StringUtils.hasText(token) && jwtUtil.validateToken(token)) {
                tokenBlacklistService.finishLogoutLater(jwtUtil.parseAccessToken(token));
            }
        } catch (RuntimeException exception) {
            log.warn("실패한 로그아웃을 나중에 마치도록 기억하지 못했습니다. 원인 종류: {}", exception.getClass().getSimpleName());
        }
    }

    private void authenticateOrRefuse(String token) {
        try {
            authenticate(token);
        } catch (DataAccessException | TransactionException exception) {
            log.error("로그인 정보를 DB 에서 확인하지 못했습니다. 원인 종류: {}", exception.getClass().getSimpleName());
            throw new CustomAuthenticationException(ErrorCode.TOKEN_CHECK_UNAVAILABLE);
        }
    }

    private void authenticate(String token) {
        if (jwtUtil.validateToken(token)) {
            AccessToken accessToken = jwtUtil.parseAccessToken(token);
            Long userId = accessToken.getUserId();

            tokenBlacklistService.requireActive(accessToken);

            var authentication = jwtUtil.getAuthentication(token);
            SecurityContextHolder.getContext().setAuthentication(authentication);

            String primaryInttCd = accessToken.getInttCd();

            boolean isAdmin = authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .anyMatch(auth -> auth.equals(ROLE_PREFIX + ADMIN_ROLE));

            TenantContext.setAdmin(isAdmin);

            if (isAdmin) {
                if (StringUtils.hasText(primaryInttCd) && tenantResolver.isActiveInstitution(primaryInttCd)) {
                    TenantContext.setTenantIds(List.of(primaryInttCd));
                    TenantContext.setTenantId(primaryInttCd);
                }
            } else if (userId != null) {
                if (StringUtils.hasText(primaryInttCd) && !tenantResolver.isActiveInstitution(primaryInttCd)) {
                    throw new CustomAuthenticationException("사용이 중지된 병원입니다.");
                }
                List<String> institutionCodes = tenantResolver.findInstitutionCodesByUserId(userId).stream()
                        .filter(tenantResolver::isActiveInstitution)
                        .toList();
                if (!institutionCodes.isEmpty()) {
                    TenantContext.setTenantIds(institutionCodes);

                    if (primaryInttCd != null && institutionCodes.contains(primaryInttCd)) {
                        TenantContext.setTenantId(primaryInttCd);
                    }
                }
            }

            log.debug("Security Context에 인증 정보를 저장 성공. 인증된 사용자: {}, 권한: {}, 기본기관코드: {}, 소속기관코드: {}, 관리자: {}",
                    authentication.getPrincipal(), authentication.getAuthorities(),
                    primaryInttCd, TenantContext.getTenantIds(), isAdmin);
        } else {
            throw new CustomAuthenticationException("유효하지 않은 토큰입니다.");
        }
    }
}
