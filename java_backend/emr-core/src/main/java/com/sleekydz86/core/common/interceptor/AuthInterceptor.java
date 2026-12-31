package com.sleekydz86.core.common.interceptor;

import com.sleekydz86.core.security.jwt.JwtAuthenticationEntryPoint;
import com.sleekydz86.core.common.annotation.AuthRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import java.util.Arrays;

@Component
@Slf4j
public class AuthInterceptor implements HandlerInterceptor {

    // 관리자는 @AuthRole 목록과 관계없이 모든 API를 쓸 수 있다.
    private static final String ADMIN_ROLE = "ADMIN";

    private final ObjectProvider<DelegatedPermissionChecker> delegatedPermissions;

    public AuthInterceptor() {
        this(null);
    }

    @Autowired
    public AuthInterceptor(ObjectProvider<DelegatedPermissionChecker> delegatedPermissions) {
        this.delegatedPermissions = delegatedPermissions;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        AuthRole authCheck = method.getMethodAnnotation(AuthRole.class);
        if (authCheck == null) {
            return true;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken) {
            log.warn("인증 정보가 없습니다. 로그인 필요.");
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, JwtAuthenticationEntryPoint.CHALLENGE);
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "로그인이 필요합니다.");
            return false;
        }

        String[] allowedRoles = authCheck.value().length > 0 ? authCheck.value() : authCheck.roles();
        if (allowedRoles.length == 0) {

            return true;
        }

        boolean hasAccess = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority().replace("ROLE_", ""))
                .anyMatch(role -> ADMIN_ROLE.equals(role) || Arrays.asList(allowedRoles).contains(role));

        if (!hasAccess && !isDelegated(authentication, authCheck)) {
            log.warn("접근 거부: {} (요청 URI: {})", authentication.getAuthorities(), request.getRequestURI());
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "권한이 없습니다.");
            return false;
        }

        return true;
    }

    private boolean isDelegated(Authentication authentication, AuthRole authCheck) {
        String[] every = authCheck.permissions();
        String[] any = authCheck.anyPermissions();
        if (every.length + any.length == 0 || delegatedPermissions == null) {
            return false;
        }
        DelegatedPermissionChecker checker = delegatedPermissions.getIfAvailable();
        String userId = authentication.getName();
        if (checker == null || userId == null || !userId.matches("[0-9]{1,18}")) {
            return false;
        }
        Long id = Long.valueOf(userId);
        return (every.length == 0 || checker.holdsAll(id, every))
                && (any.length == 0 || Arrays.stream(any).anyMatch(permission -> checker.holdsAll(id, permission)));
    }
}
