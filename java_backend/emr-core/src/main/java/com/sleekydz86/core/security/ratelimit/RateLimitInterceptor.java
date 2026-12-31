package com.sleekydz86.core.security.ratelimit;

import com.sleekydz86.core.security.jwt.ErrorCode;
import com.sleekydz86.core.security.jwt.JwtSendErrorService;
import com.sleekydz86.core.security.ratelimit.RateLimitCounter.Limit;
import com.sleekydz86.core.tenant.TenantContext;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final Set<String> LOGIN_PATHS = Set.of("/api/auth/login",
            "/api/auth/password/reset-request", "/api/auth/password/reset");
    private static final Set<String> SIGNUP_PATHS = Set.of("/api/auth/register", "/api/auth/invite/check", "/api/auth/invite/email-code");
    private static final String REFRESH_PATH = "/api/auth/refresh";

    private final JwtSendErrorService jwtSendErrorService;
    private final RateLimitCounter counter;
    private final ClientAddressResolver addressResolver;
    private final RateLimitProperties properties;

    private record Rule(Limit limit, ErrorCode refusal) {
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (request.getDispatcherType() != DispatcherType.REQUEST) {
            return true;
        }
        List<Rule> rules = rulesFor(request);
        RateLimitCounter.Result result = counter.count(rules.stream().map(Rule::limit).toList());
        if (result.allowed()) {
            return true;
        }
        long seconds = Math.max(1, (result.retryAfterMillis() + 999) / 1000);
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(seconds));
        jwtSendErrorService.sendErrorResponseProcess(response, rules.get(result.exceeded()).refusal(), 429);
        return false;
    }

    private List<Rule> rulesFor(HttpServletRequest request) {
        String path = String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        if (LOGIN_PATHS.contains(path)) {
            return List.of(new Rule(new Limit("login:" + addressResolver.resolve(request), properties.loginPerAddress()),
                    ErrorCode.LOGIN_RATE_LIMIT_EXCEEDED));
        }
        if (SIGNUP_PATHS.contains(path)) {
            return List.of(new Rule(new Limit("signup:" + addressResolver.resolve(request), properties.loginPerAddress()),
                    ErrorCode.LOGIN_RATE_LIMIT_EXCEEDED));
        }
        if (REFRESH_PATH.equals(path)) {
            return List.of(new Rule(new Limit("refresh:" + addressResolver.resolve(request), properties.refreshPerAddress()),
                    ErrorCode.LOGIN_RATE_LIMIT_EXCEEDED));
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken) {
            return List.of(new Rule(new Limit("address:" + addressResolver.resolve(request), properties.perAddress()),
                    ErrorCode.RATE_LIMIT_EXCEEDED));
        }
        Rule user = new Rule(new Limit("user:" + authentication.getName(), properties.perUser()), ErrorCode.RATE_LIMIT_EXCEEDED);
        String institution = TenantContext.getTenantId();
        return institution == null ? List.of(user) : List.of(user,
                new Rule(new Limit("institution:" + institution, properties.perInstitution()), ErrorCode.INSTITUTION_RATE_LIMIT_EXCEEDED));
    }
}
