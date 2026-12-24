package com.sleekydz86.app.openapi;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

@Order(Ordered.HIGHEST_PRECEDENCE)
public class ClosedApiDocumentFilter extends OncePerRequestFilter {

    private static final List<PathPattern> DOCUMENT_PATHS = Stream.of("/swagger", "/swagger-ui.html", "/swagger-ui/**",
                    "/api-docs", "/api-docs.yaml", "/api-docs/**", "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/**",
                    "/webjars/swagger-ui/**")
            .map(PathPatternParser.defaultInstance::parse).toList();

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        PathContainer path = ServletRequestPathUtils.parse(request).pathWithinApplication();
        return DOCUMENT_PATHS.stream().noneMatch(pattern -> pattern.matches(path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"status\":404,\"message\":\"요청한 리소스를 찾을 수 없습니다.\",\"errorCode\":\"NOT_FOUND\"}");
    }
}
