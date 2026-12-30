package com.sleekydz86.care.signature.dto;

import com.sleekydz86.care.signature.entity.SignatureMethod;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "내 서명 등록과 변경 요청")
public record SignatureRegisterRequest(
        @Schema(description = "등록 방법. DRAW 는 직접 그림, UPLOAD 는 사진", requiredMode = Schema.RequiredMode.REQUIRED)
        SignatureMethod method,
        @Schema(description = "서명 그림. PNG 를 Base64 로 바꾼 글자이며 그림은 300KB 이하", requiredMode = Schema.RequiredMode.REQUIRED)
        String imagePngBase64,
        @Schema(description = "본인 확인용 로그인 비밀번호", requiredMode = Schema.RequiredMode.REQUIRED)
        String password) {

    @Override
    public String toString() {
        return "SignatureRegisterRequest[method=" + method + "]";
    }
}
