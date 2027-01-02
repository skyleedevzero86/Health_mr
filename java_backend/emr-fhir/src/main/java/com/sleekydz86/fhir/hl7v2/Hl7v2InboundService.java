package com.sleekydz86.fhir.hl7v2;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class Hl7v2InboundService {

    private static final String AUDIT_ENTITY = "HL7_INBOUND";

    private final Hl7InboundMessageRepository repository;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;
    private final List<Hl7v2AcceptedHandler> acceptedHandlers;

    public String receive(Long userId, String raw) {
        String institution = TenantContext.requireTenantId();
        LocalDateTime now = LocalDateTime.now();
        Hl7v2AdtData data;
        try {
            data = Hl7v2AdtCodec.read(raw);
        } catch (Hl7v2Exception e) {
            return Hl7v2Ack.forFailure(e, newAckId(), now);
        }
        String hash = sha256(canonical(raw));
        String app = cut(data.sendingApplication());
        String facility = cut(data.sendingFacility());
        Hl7InboundMessageEntity existing = repository
                .findBySendingAppAndSendingFacilityAndControlId(app, facility, data.controlId()).orElse(null);
        if (existing != null) {
            return replayOrConflict(existing, hash, data.controlId(), now);
        }
        String ack = Hl7v2Ack.accept(data.controlId(), newAckId(), now);
        Hl7InboundMessageEntity record = Hl7InboundMessageEntity.of(data.controlId(), hash,
                "ADT^" + data.eventType(), app, facility, "AA", ack, userId);
        try {
            transactionTemplate.executeWithoutResult(status -> {
                repository.saveAndFlush(record);
                Hl7v2Message message = Hl7v2Message.parse(raw);
                acceptedHandlers.forEach(handler -> handler.accepted(record.getMessageId(), data, message));
                auditService.logAuditRequired(userId, "HL7_RECEIVE", AUDIT_ENTITY, data.controlId(), null,
                        "type=ADT^" + data.eventType() + " institution=" + institution + " sha256=" + hash, null, null);
            });
            return ack;
        } catch (DataIntegrityViolationException duplicate) {
            Hl7InboundMessageEntity winner = repository
                    .findBySendingAppAndSendingFacilityAndControlId(app, facility, data.controlId())
                    .orElseThrow(() -> duplicate);
            return replayOrConflict(winner, hash, data.controlId(), now);
        }
    }

    private String replayOrConflict(Hl7InboundMessageEntity existing, String hash, String controlId, LocalDateTime now) {
        boolean elsewhere = acceptedHandlers.stream().anyMatch(handler -> handler.acceptedElsewhere(existing.getMessageId()));
        if (!elsewhere && existing.getPayloadSha256().equals(hash)) {
            return existing.getAckMessage();
        }
        Hl7v2Exception conflict = new Hl7v2Exception(Hl7v2Exception.Kind.INVALID, "제어 번호 충돌",
                List.of(new Hl7v2Error("DUPLICATE_ID_CONFLICT", "MSH", 10, elsewhere ? "이미 다른 곳에서 받은 제어 번호" : "같은 제어 번호에 다른 내용")), controlId);
        return Hl7v2Ack.forFailure(conflict, newAckId(), now);
    }

    static String canonical(String raw) {
        String text = raw;
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.startsWith("\u000B")) {
            text = text.substring(1);
        }
        int end = text.indexOf('\u001C');
        if (end >= 0) {
            text = text.substring(0, end);
        }
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\r\n|\r|\n", -1)) {
            if (!line.isEmpty()) {
                out.append(line).append('\r');
            }
        }
        return out.toString();
    }

    private static String cut(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.length() > 50 ? value.substring(0, 50) : value;
    }

    private static String newAckId() {
        return "HMR" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
