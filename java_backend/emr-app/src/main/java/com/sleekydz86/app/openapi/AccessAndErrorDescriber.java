package com.sleekydz86.app.openapi;

import com.sleekydz86.core.common.annotation.AuthRole;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springframework.web.method.HandlerMethod;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class AccessAndErrorDescriber implements GlobalOperationCustomizer {

    private static final Map<String, String> ROLE_NAMES = Map.of("ADMIN", "시스템 관리자", "DOCTOR", "의사", "NURSE", "간호사",
            "STAFF", "원무", "PHARMACIST", "약사", "MEDICAL_RECORDS", "의무기록", "WAIT", "승인 대기");
    private static final List<String> WITHOUT_LOGIN = List.of("AuthController.register", "AuthController.login",
            "AuthController.refreshToken", "AuthController.requestPasswordReset", "AuthController.resetPassword",
            "AuthController.checkInvite", "AuthController.sendInviteEmailCode");

    @Override
    public Operation customize(Operation operation, HandlerMethod method) {
        boolean open = WITHOUT_LOGIN.contains(method.getBeanType().getSimpleName() + "." + method.getMethod().getName());
        String access = open ? "로그인하지 않아도 쓸 수 있음" : accessOf(method.getMethodAnnotation(AuthRole.class));
        String written = operation.getDescription();
        operation.setDescription((written == null || written.isBlank() ? "" : written + "\n\n") + "**사용할 수 있는 사람** " + access);
        if (open) {
            operation.setSecurity(List.of());
        }
        describeErrors(operation, open);
        return operation;
    }

    static String accessOf(AuthRole rule) {
        String[] roles = rule == null ? new String[0] : rule.value().length > 0 ? rule.value() : rule.roles();
        if (roles.length == 0) {
            return "로그인한 직원. 업무에 따라 서버가 더 확인할 수 있음";
        }
        String text = Arrays.stream(roles).map(role -> ROLE_NAMES.getOrDefault(role, role)).collect(Collectors.joining(", "));
        if (!Arrays.asList(roles).contains("ADMIN")) {
            text += ", 시스템 관리자";
        }
        if (rule.permissions().length > 0) {
            text += ". 다른 직군은 다음 업무 권한이 모두 있어야 함 " + String.join(", ", rule.permissions());
        }
        if (rule.anyPermissions().length > 0) {
            text += (rule.permissions().length > 0 ? ". 그리고 다음 가운데 하나가 있어야 함 " : ". 다른 직군은 다음 업무 권한 가운데 하나가 있어야 함 ")
                    + String.join(", ", rule.anyPermissions());
        }
        return text + ". 업무에 따라 서버가 더 확인할 수 있음";
    }

    private static void describeErrors(Operation operation, boolean open) {
        ApiResponses responses = operation.getResponses() == null ? new ApiResponses() : operation.getResponses();
        operation.setResponses(responses);
        add(responses, "400", "보낸 값이 잘못됐거나 업무 규칙에 맞지 않음");
        add(responses, "401", open ? "로그인 정보가 맞지 않음" : "토큰을 보내지 않았거나 로그인이 끝났거나 토큰이 맞지 않음");
        if (!open) {
            add(responses, "403", "로그인은 했지만 권한이 없거나 일할 병원이 확인되지 않음");
            add(responses, "404", "자료가 없음. 다른 병원의 자료도 없는 것으로 답함");
        }
        add(responses, "409", "이미 있거나 다른 직원이 먼저 바꿈");
        add(responses, "429", "요청이 너무 많음");
        add(responses, "500", "서버 오류");
    }

    private static void add(ApiResponses responses, String status, String description) {
        if (!responses.containsKey(status)) {
            responses.addApiResponse(status, new ApiResponse().description(description));
        }
    }
}
