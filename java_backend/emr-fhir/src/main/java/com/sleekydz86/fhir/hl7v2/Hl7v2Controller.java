package com.sleekydz86.fhir.hl7v2;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Tag(name = "HL7 v2 연계")
@RestController
@RequestMapping("/api/interop/hl7v2")
@RequiredArgsConstructor
public class Hl7v2Controller {

    private static final MediaType HL7_TEXT = new MediaType("text", "plain", StandardCharsets.UTF_8);

    static final int MAX_BODY_BYTES = 3_000_000;

    private final Hl7v2AdtService adtService;
    private final Hl7v2InboundService inboundService;

    @Operation(summary = "환자 정보 ADT 메시지 만들기")
    @GetMapping("/adt/{patientNo}")
    @AuthRole({"DOCTOR", "NURSE", "MEDICAL_RECORDS"})
    public ResponseEntity<String> adt(@AuthUser Long userId, @PathVariable("patientNo") Long patientNo,
                                      @RequestParam(value = "event", required = false) String event,
                                      @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok().contentType(HL7_TEXT).header("X-Content-Type-Options", "nosniff")
                .body(adtService.buildAdt(userId, patientNo, event, reason));
    }

    @Operation(summary = "HL7 v2 메시지 형식 검사")
    @PostMapping("/validate")
    @AuthRole({"MEDICAL_RECORDS"})
    public ResponseEntity<String> validate(HttpServletRequest request) throws IOException {
        return ResponseEntity.ok().contentType(HL7_TEXT).header("X-Content-Type-Options", "nosniff")
                .body(adtService.validate(readBody(request)));
    }

    @Operation(summary = "HL7 v2 메시지 받기")
    @PostMapping("/receive")
    @AuthRole({"MEDICAL_RECORDS"})
    public ResponseEntity<String> receive(@AuthUser Long userId, HttpServletRequest request) throws IOException {
        return ResponseEntity.ok().contentType(HL7_TEXT).header("X-Content-Type-Options", "nosniff")
                .body(inboundService.receive(userId, readBody(request)));
    }

    private static String readBody(HttpServletRequest request) throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw new ValidationException("메시지는 " + MAX_BODY_BYTES / 1_000_000 + "MB 이하여야 합니다.");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(body)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            throw new ValidationException("메시지는 UTF-8이어야 합니다.");
        }
    }
}
