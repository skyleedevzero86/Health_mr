package com.sleekydz86.fhir.hl7v2.mllp;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.fhir.hl7v2.Hl7v2Ack;
import com.sleekydz86.fhir.hl7v2.Hl7v2AdtCodec;
import com.sleekydz86.fhir.hl7v2.Hl7v2AdtData;
import com.sleekydz86.fhir.hl7v2.Hl7v2Error;
import com.sleekydz86.fhir.hl7v2.Hl7v2Exception;
import com.sleekydz86.fhir.hl7v2.Hl7v2InboundService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

@Slf4j
@RequiredArgsConstructor
public class MllpSenderGate implements Function<String, String> {

    private static final String ENCODING = "^~\\&";
    private static final int MIN_KEY_LENGTH = 32;
    private static final int APPLICATION = 2;
    private static final int FACILITY = 3;
    private static final int SECURITY = 7;
    private static final int CONTROL_ID = 9;

    private final List<MllpProperties.Sender> senders;
    private final Hl7v2InboundService inboundService;
    private final UserRepository userRepository;
    private final InstitutionService institutionService;

    @Override
    public String apply(String message) {
        int end = message.indexOf('\r');
        String[] header = (end < 0 ? message : message.substring(0, end)).split("\\|", -1);
        if (header.length <= CONTROL_ID || !header[0].equals("MSH") || !header[1].equals(ENCODING)) {
            return refuse(null, "형식");
        }
        MllpProperties.Sender sender = find(header[APPLICATION], header[FACILITY], header[SECURITY]);
        if (sender == null) {
            return refuse(header[CONTROL_ID], "보낸 곳");
        }
        if (!canReceive(sender)) {
            return refuse(header[CONTROL_ID], "담당 직원");
        }
        header[SECURITY] = "";
        String cleaned = String.join("|", header) + (end < 0 ? "" : message.substring(end));
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(sender.institution()));
        TenantContext.setTenantId(sender.institution());
        try {
            return inboundService.receive(sender.userId(), cleaned);
        } finally {
            TenantContext.clear();
        }
    }

    private MllpProperties.Sender find(String application, String facility, String key) {
        if (key.length() < MIN_KEY_LENGTH) {
            return null;
        }
        byte[] given = HexFormat.of().formatHex(sha256(key)).getBytes(StandardCharsets.US_ASCII);
        MllpProperties.Sender found = null;
        for (MllpProperties.Sender sender : senders) {
            boolean sameKey = MessageDigest.isEqual(given, sender.keySha256().getBytes(StandardCharsets.US_ASCII));
            if (sameKey && sender.application().equals(application) && sender.facility().equals(facility)) {
                found = sender;
            }
        }
        return found;
    }

    public String refuseIfReserved(String message) {
        Hl7v2AdtData data;
        try {
            data = Hl7v2AdtCodec.read(message);
        } catch (Hl7v2Exception e) {
            return null;
        }
        boolean reserved = unclear(data.sendingApplication()) || unclear(data.sendingFacility())
                || senders.stream().anyMatch(sender -> same(sender.application(), data.sendingApplication())
                && same(sender.facility(), data.sendingFacility()));
        return reserved ? refuse(data.controlId(), "따로 연결된 곳의 이름") : null;
    }

    private static boolean unclear(String name) {
        return name != null && !name.matches("[ -~가-힣]{0,50}");
    }

    private static boolean same(String reserved, String name) {
        return name != null && reserved.equalsIgnoreCase(name.trim());
    }

    private boolean canReceive(MllpProperties.Sender sender) {
        return userRepository.findById(sender.userId())
                .filter(user -> user.getAccountStatus() == AccountStatus.ACTIVE && user.getRole() == RoleType.MEDICAL_RECORDS)
                .filter(user -> institutionService.findActiveCodesOf(user.getId()).contains(sender.institution()))
                .isPresent();
    }

    private static String refuse(String controlId, String reason) {
        log.warn("HL7 수신을 거절했습니다. 까닭={}", reason);
        String known = controlId == null || !controlId.matches("[A-Za-z0-9_.-]{1,20}") ? null : controlId;
        Hl7v2Exception refused = new Hl7v2Exception(Hl7v2Exception.Kind.UNSUPPORTED, "받을 수 없는 곳",
                List.of(new Hl7v2Error("SENDER_NOT_ALLOWED", "MSH", 8, "받을 수 없는 곳")), known);
        return Hl7v2Ack.forFailure(refused, "HMR" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(),
                LocalDateTime.now());
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
