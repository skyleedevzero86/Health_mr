package com.sleekydz86.fhir.hl7v2.mllp;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@ConfigurationProperties("interop.mllp")
public record MllpProperties(Integer port, @DefaultValue("30000") int readTimeoutMillis, @DefaultValue("20") int maxConnections,
                             @DefaultValue("600000") long maxLifetimeMillis, List<Sender> senders) {

    public record Sender(String application, String facility, String keySha256, String institution, Long userId) {

        @Override
        public String toString() {
            return "Sender[institution=" + institution + "]";
        }
    }

    private static final String EMPTY_KEY_HASH = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    public MllpProperties {
        if (port == null) {
            throw new IllegalStateException("HL7 수신을 켜려면 포트를 적어야 합니다.");
        }
        senders = senders == null ? List.of() : List.copyOf(senders);
        if (senders.isEmpty()) {
            throw new IllegalStateException("HL7 수신을 켜려면 보낼 수 있는 곳을 하나 이상 적어야 합니다.");
        }
        Set<List<String>> names = new HashSet<>();
        for (Sender sender : senders) {
            if (!plain(sender.application()) || !plain(sender.facility()) || !plain(sender.institution())
                    || sender.userId() == null || sender.keySha256() == null
                    || !sender.keySha256().matches("[0-9a-f]{64}")
                    || sender.keySha256().equals(EMPTY_KEY_HASH)) {
                throw new IllegalStateException("HL7 을 보내는 곳의 이름과 기관과 열쇠 해시와 병원과 담당 직원을 모두 바르게 적어야 합니다.");
            }
            if (!names.add(List.of(sender.application().toUpperCase(Locale.ROOT), sender.facility().toUpperCase(Locale.ROOT)))) {
                throw new IllegalStateException("HL7 을 보내는 곳의 이름과 기관이 겹칩니다.");
            }
        }
    }

    private static boolean plain(String value) {
        return value != null && value.matches("[A-Za-z0-9_.-]{1,50}");
    }
}
