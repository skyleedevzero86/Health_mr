package com.sleekydz86.core.security.jwt;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import java.io.IOException;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationEntryPoint implements AuthenticationEntryPoint {

    public static final String RETRY_AFTER_SECONDS = "5";
    public static final String CHALLENGE = "Bearer";
    private static final String INVALID_TOKEN = CHALLENGE + " error=\"invalid_token\"";

    private final JwtSendErrorService jwtSendErrorService;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authenticationException) throws IOException {
        ErrorCode errorCode = authenticationException instanceof CustomAuthenticationException custom
                ? custom.getErrorCode() : ErrorCode.UNAUTHORIZED;
        if (errorCode == ErrorCode.TOKEN_CHECK_UNAVAILABLE) {
            response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        }
        if (errorCode.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE,
                    authenticationException instanceof CustomAuthenticationException ? INVALID_TOKEN : CHALLENGE);
        }
        jwtSendErrorService.sendErrorResponseProcess(response, errorCode, errorCode.getStatus());
    }
}