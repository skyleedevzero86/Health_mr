package com.sleekydz86.core.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.regex.Pattern;

public class SensitiveValueMaskingConverter extends MessageConverter {

    private static final Pattern JWT = Pattern.compile(
            "eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]*");
    private static final Pattern HASH = Pattern.compile("(?<![0-9A-Fa-f])[0-9A-Fa-f]{64}(?![0-9A-Fa-f])");
    private static final Pattern RRN = Pattern.compile(
            "(?<!\\d)(?:\\d{6}-\\d{7}|\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])-?[1-8]\\d{6})(?!\\d)");
    private static final Pattern LABELLED_RRN = Pattern.compile(
            "(?i)((?:주민 ?(?:등록 ?)?번호|rrn|jumin)(?:는|은|이|가|를|을|로|의)?(?: ?값)?[\"'\\s:=(\\[]{0,6})\\d{6}[- ]{0,3}\\d{7}(?!\\d)");

    private static final Pattern MOBILE = Pattern.compile("(?<![0-9A-Za-z])01[016789][- ]?\\d{3,4}[- ]?\\d{4}(?![0-9A-Za-z])");
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]{1,63}(?:\\.[A-Za-z0-9-]{1,63}){0,8}\\.[A-Za-z]{2,24}");

    public static String mask(String message) {
        if (message == null || message.isEmpty()) {
            return message;
        }
        String masked = JWT.matcher(message).replaceAll("[MASKED_JWT]");
        masked = HASH.matcher(masked).replaceAll("[MASKED_HASH]");
        masked = RRN.matcher(masked).replaceAll("[MASKED_RRN]");
        masked = LABELLED_RRN.matcher(masked).replaceAll("$1[MASKED_RRN]");
        masked = MOBILE.matcher(masked).replaceAll("[MASKED_PHONE]");
        return EMAIL.matcher(masked).replaceAll("[MASKED_EMAIL]");
    }

    @Override
    public String convert(ILoggingEvent event) {
        return mask(super.convert(event));
    }
}
