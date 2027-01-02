package com.sleekydz86.care.consent.fhir;

import ca.uhn.fhir.context.FhirContext;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.fhir.web.FhirEndpoint;
import com.sleekydz86.fhir.web.FhirResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "FHIR R4 조회")
@RestController
@RequestMapping("/fhir")
@RequiredArgsConstructor
public class ConsentFhirController implements FhirEndpoint {
    private static final String CONSENT_RULE = "확정한 동의서와 정정본으로 바뀐 옛 동의서만 준다. 확정한 것은 active 로 바뀐 것은 inactive 로 준다. 발행이나 서명 단계와 취소한 정정본은 없는 것으로 답한다. 지금 병원의 자료만 주고 누가 봤는지 조회 기록을 남긴다.";
    private static final String DOCUMENT_RULE = "확정한 동의서 문서와 정정본으로 바뀐 옛 문서만 준다. 확정한 것은 current 로 바뀐 것은 superseded 로 주고 정정본에는 어느 문서를 대신하는지 replaces 로 적는다. 파일 내용은 넣지 않고 형식과 크기와 해시만 준다. 지금 병원의 자료만 주고 누가 봤는지 조회 기록을 남긴다.";
    private static final String REASON = "조회 사유. 적지 않아도 되며 200자까지 적는다";
    private static final String PATIENT = "환자. Patient/번호 모양으로 적는다";

    private final ConsentFhirService service;
    private final FhirContext context;

    @Operation(summary = "동의 자원 조회", description = CONSENT_RULE)
    @GetMapping(value = "/Consent/{id}", produces = FhirResponses.FHIR_JSON)
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<String> consent(@AuthUser Long userId, @PathVariable Long id,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return FhirResponses.of(context, service.consent(userId, id, reason));
    }

    @Operation(summary = "동의 자원 검색", description = CONSENT_RULE)
    @GetMapping(value = "/Consent", produces = FhirResponses.FHIR_JSON)
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<String> consents(@AuthUser Long userId,
            @Parameter(description = PATIENT) @RequestParam String patient,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return FhirResponses.of(context, service.consents(userId, patient, reason));
    }

    @Operation(summary = "동의서 문서 자원 조회", description = DOCUMENT_RULE)
    @GetMapping(value = "/DocumentReference/{id}", produces = FhirResponses.FHIR_JSON)
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<String> document(@AuthUser Long userId, @PathVariable Long id,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return FhirResponses.of(context, service.document(userId, id, reason));
    }

    @Operation(summary = "동의서 문서 자원 검색", description = DOCUMENT_RULE)
    @GetMapping(value = "/DocumentReference", produces = FhirResponses.FHIR_JSON)
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<String> documents(@AuthUser Long userId,
            @Parameter(description = PATIENT) @RequestParam String subject,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return FhirResponses.of(context, service.documents(userId, subject, reason));
    }
}
