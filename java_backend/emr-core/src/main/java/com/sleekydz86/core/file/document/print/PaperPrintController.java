package com.sleekydz86.core.file.document.print;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "문서 출력 기록")
@RestController
@RequestMapping("/api/document-prints")
@RequiredArgsConstructor
public class PaperPrintController {

    private final DocumentPrintLog documentPrintLog;

    @Operation(summary = "종이 출력 기록",
            description = "영수증이나 처방전이나 진단서를 인쇄하기 직전에 부른다. 누가 언제 어떤 문서를 출력했는지 "
                    + "문서마다 한 줄씩 출력 기록 파일에 남긴다. 출력한 사람과 병원은 로그인 정보에서 가져온다. "
                    + "인쇄 창에서 취소해도 기록은 남는다")
    @ApiResponse(responseCode = "204", description = "기록됨")
    @PostMapping
    @AuthRole({"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<Void> record(@Valid @RequestBody PaperPrintRequest request) {
        TenantContext.requireTenantId();
        request.papers().forEach(documentPrintLog::recordPaper);
        return ResponseEntity.noContent().build();
    }
}
