package com.sleekydz86.core.security.encryption;

public final class UnreadableValue {

    public static final String TEXT = "해독 불가\u200B";

    private UnreadableValue() {
    }

    public static boolean is(String value) {
        return TEXT.equals(value);
    }

    public static String orNull(String value) {
        return is(value) ? null : value;
    }

    static void requireReadable(String value) {
        if (is(value)) {
            throw new IllegalStateException("해독하지 못한 값은 저장하지 않습니다. 저장된 암호문을 그대로 둡니다.");
        }
    }
}
