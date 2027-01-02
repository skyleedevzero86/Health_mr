package com.sleekydz86.core.common.exception.handler;

import com.sleekydz86.core.security.jwt.JwtAuthenticationEntryPoint;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import com.sleekydz86.core.common.exception.ConstraintViolationDiagnostics;
import com.sleekydz86.core.common.exception.ErrorCode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.security.jwt.CustomAuthenticationException;
import com.sleekydz86.core.security.jwt.CustomErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BaseException.class)
    public ResponseEntity<CustomErrorResponse> handleBaseException(
            BaseException e, HttpServletRequest request) {
        log.error("BaseException 발생: {}", e.getMessage(), e);
        CustomErrorResponse response = CustomErrorResponse.of(
                e.getErrorCode().getStatus(),
                e.getMessage(),
                e.getErrorCode().name(),
                request.getRequestURI()
        );
        return withChallenge(e.getErrorCode().getStatus()).body(response);
    }

    private static ResponseEntity.BodyBuilder withChallenge(int status) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);
        return status == HttpStatus.UNAUTHORIZED.value()
                ? builder.header(HttpHeaders.WWW_AUTHENTICATE, JwtAuthenticationEntryPoint.CHALLENGE) : builder;
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<CustomErrorResponse> handleMaxUploadSizeExceededException(
            MaxUploadSizeExceededException e, HttpServletRequest request) {
        log.warn("올린 파일이 한도를 넘어 거절했습니다. 주소={}", request.getRequestURI());
        ErrorCode code = ErrorCode.UPLOAD_TOO_LARGE;
        return ResponseEntity.status(code.getStatus())
                .body(CustomErrorResponse.of(code.getStatus(), code.getMessage(), code.name(), request.getRequestURI()));
    }

    @ExceptionHandler(CustomAuthenticationException.class)
    public ResponseEntity<CustomErrorResponse> handleCustomAuthenticationException(
            CustomAuthenticationException e, HttpServletRequest request) {
        log.error("CustomAuthenticationException 발생: {}", e.getMessage(), e);
        CustomErrorResponse response = CustomErrorResponse.of(
                e.getErrorCode().getStatus(),
                e.getMessage(),
                e.getErrorCode().name(),
                request.getRequestURI()
        );
        var builder = withChallenge(e.getErrorCode().getStatus());
        if (e.getErrorCode() == com.sleekydz86.core.security.jwt.ErrorCode.TOKEN_CHECK_UNAVAILABLE) {
            builder.header(HttpHeaders.RETRY_AFTER, JwtAuthenticationEntryPoint.RETRY_AFTER_SECONDS);
        }
        return builder.body(response);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<CustomErrorResponse> handleAccessDeniedException(
            AccessDeniedException e, HttpServletRequest request) {
        log.error("AccessDeniedException 발생: {}", e.getMessage(), e);
        CustomErrorResponse response = CustomErrorResponse.of(
                ErrorCode.ACCESS_FORBIDDEN.getStatus(),
                ErrorCode.ACCESS_FORBIDDEN.getMessage(),
                ErrorCode.ACCESS_FORBIDDEN.name(),
                request.getRequestURI()
        );
        return ResponseEntity.status(ErrorCode.ACCESS_FORBIDDEN.getStatus()).body(response);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<CustomErrorResponse> handleMethodArgumentNotValidException(
            MethodArgumentNotValidException e, HttpServletRequest request) {
        log.error("MethodArgumentNotValidException 발생: fields={}", e.getBindingResult().getFieldErrors().stream()
                .map(fieldError -> fieldError.getField() + ":" + fieldError.getCode())
                .toList());

        Map<String, Object> details = e.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        FieldError::getField,
                        fieldError -> fieldError.getDefaultMessage() != null ? fieldError.getDefaultMessage() : "유효하지 않은 값",
                        (existing, replacement) -> existing
                ));

        CustomErrorResponse response = CustomErrorResponse.of(
                ErrorCode.VALIDATION_ERROR.getStatus(),
                ErrorCode.VALIDATION_ERROR.getMessage(),
                ErrorCode.VALIDATION_ERROR.name(),
                request.getRequestURI(),
                details
        );
        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.getStatus()).body(response);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<CustomErrorResponse> handleDataIntegrityViolationException(
            DataIntegrityViolationException e, HttpServletRequest request) {
        log.error("DataIntegrityViolationException 발생: {}", ConstraintViolationDiagnostics.from(e).describe());
        CustomErrorResponse response = CustomErrorResponse.of(
                ErrorCode.DUPLICATE_ERROR.getStatus(),
                ErrorCode.DUPLICATE_ERROR.getMessage(),
                ErrorCode.DUPLICATE_ERROR.name(),
                request.getRequestURI()
        );
        return ResponseEntity.status(ErrorCode.DUPLICATE_ERROR.getStatus()).body(response);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<CustomErrorResponse> handleHttpRequestMethodNotSupportedException(
            HttpRequestMethodNotSupportedException e, HttpServletRequest request) {
        log.error("HttpRequestMethodNotSupportedException 발생: {}", e.getMessage(), e);
        CustomErrorResponse response = CustomErrorResponse.of(
                ErrorCode.BAD_REQUEST.getStatus(),
                "지원하지 않는 HTTP 메서드입니다: " + e.getMethod(),
                ErrorCode.BAD_REQUEST.name(),
                request.getRequestURI()
        );
        return ResponseEntity.status(ErrorCode.BAD_REQUEST.getStatus()).body(response);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<CustomErrorResponse> handleUnknownAddress(Exception e, HttpServletRequest request) {
        log.warn("없는 주소를 불렀습니다. 방식={} 예외 종류={}", request.getMethod(), e.getClass().getSimpleName());
        ErrorCode code = ErrorCode.NOT_FOUND;
        return ResponseEntity.status(code.getStatus())
                .body(CustomErrorResponse.of(code.getStatus(), code.getMessage(), code.name(), request.getRequestURI()));
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MissingServletRequestPartException.class,
            MissingRequestHeaderException.class})
    public ResponseEntity<CustomErrorResponse> handleMissingValue(Exception e, HttpServletRequest request) {
        String name = e instanceof MissingServletRequestParameterException parameter ? parameter.getParameterName()
                : e instanceof MissingServletRequestPartException part ? part.getRequestPartName()
                : ((MissingRequestHeaderException) e).getHeaderName();
        log.warn("필수 값이 없어 거절했습니다. 방식={} 주소={} 이름={}", request.getMethod(), request.getRequestURI(), name);
        ErrorCode code = ErrorCode.VALIDATION_ERROR;
        return ResponseEntity.status(code.getStatus())
                .body(CustomErrorResponse.of(code.getStatus(), code.getMessage(), code.name(), request.getRequestURI(),
                        Map.of(name, "필수 값입니다.")));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, HttpMediaTypeNotSupportedException.class})
    public ResponseEntity<CustomErrorResponse> handleUnreadableBody(Exception e, HttpServletRequest request) {
        logUnreadable(e, "본문", request);
        ErrorCode code = ErrorCode.BAD_REQUEST;
        return ResponseEntity.status(code.getStatus())
                .body(CustomErrorResponse.of(code.getStatus(), code.getMessage(), code.name(), request.getRequestURI()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<CustomErrorResponse> handleMismatchedValue(
            MethodArgumentTypeMismatchException e, HttpServletRequest request) {
        logUnreadable(e, e.getRequiredType(), request);
        ErrorCode code = ErrorCode.VALIDATION_ERROR;
        return ResponseEntity.status(code.getStatus())
                .body(CustomErrorResponse.of(code.getStatus(), code.getMessage(), code.name(), request.getRequestURI(),
                        Map.of(e.getName(), "형식이 맞지 않습니다.")));
    }

    private static void logUnreadable(Exception e, Object expected, HttpServletRequest request) {
        log.warn("요청 값을 읽지 못해 거절했습니다. 방식={} 주소 틀={} 예외 종류={} 원인 종류={} 받을 형식={}", request.getMethod(),
                request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE), e.getClass().getName(),
                e.getCause() == null ? "없음" : e.getCause().getClass().getName(), expected);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<CustomErrorResponse> handleException(
            Exception e, HttpServletRequest request) {
        if (e instanceof TypeMismatchException mismatch) {
            log.error("서버 안에서 값을 바꾸지 못했습니다. 방식={} 주소 틀={} 예외 종류={} 원인 종류={} 받을 형식={}", request.getMethod(),
                    request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE), e.getClass().getName(),
                    e.getCause() == null ? "없음" : e.getCause().getClass().getName(),
                    mismatch.getRequiredType());
        } else {
            log.error("예상치 못한 예외 발생: {}", e.getMessage(), e);
        }

        CustomErrorResponse response = CustomErrorResponse.of(
                ErrorCode.INTERNAL_SERVER_ERROR.getStatus(),
                ErrorCode.INTERNAL_SERVER_ERROR.getMessage(),
                ErrorCode.INTERNAL_SERVER_ERROR.name(),
                request.getRequestURI()
        );
        return ResponseEntity.status(ErrorCode.INTERNAL_SERVER_ERROR.getStatus()).body(response);
    }
}
