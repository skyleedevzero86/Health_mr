package com.sleekydz86.core.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.regex.Pattern;

public class SensitiveValueMaskingConverter extends MessageConverter {

    private static final Pattern HASH = Pattern.compile("(?<![0-9A-Fa-f])[0-9A-Fa-f]{64}(?![0-9A-Fa-f])");
    private static final Pattern RRN = Pattern.compile(
            "(?<!\\d)\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])-?[1-8]\\d{6}(?!\\d)");

    public static String mask(String message) {
        if (message == null || message.isEmpty()) {
            return message;
        }
        String masked = HASH.matcher(message).replaceAll("[MASKED_HASH]");
        return RRN.matcher(masked).replaceAll("[MASKED_RRN]");
    }

    @Override
    public String convert(ILoggingEvent event) {
        return mask(super.convert(event));
    }
}
