package com.sleekydz86.fhir.web;

import ca.uhn.fhir.context.FhirContext;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.fhir.service.FhirReadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Bundle;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@Tag(name = "FHIR R4 조회")
@RestController
@RequestMapping("/fhir")
public class FhirController {
    public static final String FHIR_JSON = "application/fhir+json";
    private static final String READ_RULE = "지금 병원의 자료만 준다. 일반 화면과 같은 권한으로 조회하고 연락처와 주소는 같은 규칙으로 가린다. 누가 봤는지 조회 기록을 남기며 기록을 남기지 못하면 자료를 주지 않는다.";
    private static final String REASON = "조회 사유. 적지 않아도 되며 200자까지 적는다";

    private final FhirReadService service;
    private final FhirContext context;

    public FhirController(FhirReadService service, FhirContext context) {
        this.service = service;
        this.context = context;
    }

    @Operation(summary = "환자 자원 조회", description = READ_RULE)
    @GetMapping(value = "/Patient/{id}", produces = FHIR_JSON)
    @AuthRole({"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<String> patient(@AuthUser Long userId, @PathVariable Long id,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.patient(userId, id, reason));
    }

    @Operation(summary = "환자 자원 검색", description = READ_RULE)
    @GetMapping(value = "/Patient", produces = FHIR_JSON)
    @AuthRole({"STAFF", "DOCTOR", "NURSE", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<String> patients(@AuthUser Long userId, @RequestParam(required = false) String name,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.patients(userId, name, reason));
    }

    @Operation(summary = "의료진 자원 조회", description = READ_RULE)
    @GetMapping(value = "/Practitioner/{id}", produces = FHIR_JSON)
    @AuthRole({"DOCTOR", "NURSE", "STAFF", "PHARMACIST", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<String> practitioner(@AuthUser Long userId, @PathVariable Long id,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.practitioner(userId, id, reason));
    }

    @Operation(summary = "의료진 자원 검색", description = READ_RULE)
    @GetMapping(value = "/Practitioner", produces = FHIR_JSON)
    @AuthRole({"DOCTOR", "NURSE", "STAFF", "ADMIN"})
    public ResponseEntity<String> practitioners(@AuthUser Long userId, @RequestParam(required = false) String name,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.practitioners(userId, name, reason));
    }

    @Operation(summary = "진료 자원 조회", description = READ_RULE)
    @GetMapping(value = "/Encounter/{id}", produces = FHIR_JSON)
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<String> encounter(@AuthUser Long userId, @PathVariable Long id,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.encounter(userId, id, reason));
    }

    @Operation(summary = "진료 자원 검색", description = READ_RULE)
    @GetMapping(value = "/Encounter", produces = FHIR_JSON)
    @AuthRole({"DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<String> encounters(@AuthUser Long userId, @RequestParam String subject,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.encounters(userId, subject, reason));
    }

    @Operation(summary = "검사 결과 자원 조회", description = READ_RULE + " 의사가 확정하기 전의 검사 결과는 preliminary 로 확정한 결과는 final 로 준다.")
    @GetMapping(value = "/Observation/{id}", produces = FHIR_JSON)
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<String> observation(@AuthUser Long userId, @PathVariable Long id,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.observation(userId, id, reason));
    }

    @Operation(summary = "검사 결과 자원 검색", description = READ_RULE + " 의사가 확정하기 전의 검사 결과는 preliminary 로 확정한 결과는 final 로 준다.")
    @GetMapping(value = "/Observation", produces = FHIR_JSON)
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS", "ADMIN"})
    public ResponseEntity<String> observations(@AuthUser Long userId, @RequestParam String subject, @RequestParam(required = false) String code,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.observations(userId, subject, code, reason));
    }

    @Operation(summary = "진단 자원 조회", description = READ_RULE)
    @GetMapping(value = "/Condition/{id}", produces = FHIR_JSON)
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<String> condition(@AuthUser Long userId, @PathVariable Long id,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.condition(userId, id, reason));
    }

    @Operation(summary = "진단 자원 검색", description = READ_RULE)
    @GetMapping(value = "/Condition", produces = FHIR_JSON)
    @AuthRole({"STAFF", "DOCTOR", "ADMIN", "NURSE"})
    public ResponseEntity<String> conditions(@AuthUser Long userId, @RequestParam String subject,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.conditions(userId, subject, reason));
    }

    @Operation(summary = "처방 자원 조회", description = READ_RULE)
    @GetMapping(value = "/MedicationRequest/{id}", produces = FHIR_JSON)
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<String> medicationRequest(@AuthUser Long userId, @PathVariable Long id,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.medicationRequest(userId, id, reason));
    }

    @Operation(summary = "처방 자원 검색", description = READ_RULE)
    @GetMapping(value = "/MedicationRequest", produces = FHIR_JSON)
    @AuthRole({"DOCTOR", "ADMIN", "NURSE", "PHARMACIST"})
    public ResponseEntity<String> medicationRequests(@AuthUser Long userId, @RequestParam String subject,
            @Parameter(description = REASON) @RequestParam(required = false) String reason) {
        return response(service.medicationRequests(userId, subject, reason));
    }

    private ResponseEntity<String> response(IBaseResource resource) {
        if (resource instanceof Bundle bundle) {
            String base = ServletUriComponentsBuilder.fromCurrentContextPath().path("/fhir/").toUriString();
            bundle.getEntry().forEach(entry -> entry.setFullUrl(base + entry.getFullUrl()));
        }
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.parseMediaType(FHIR_JSON))
                .body(context.newJsonParser().encodeResourceToString(resource));
    }
}
