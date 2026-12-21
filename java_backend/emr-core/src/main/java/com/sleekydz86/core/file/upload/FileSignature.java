package com.sleekydz86.core.file.upload;

public final class FileSignature {

    private FileSignature() {
    }

    public static boolean matches(String contentType, byte[] head, int length) {
        if (contentType == null || head == null) {
            return false;
        }
        return switch (contentType) {
            case "image/jpeg" -> startsWith(head, length, 0xFF, 0xD8, 0xFF);
            case "image/png" -> startsWith(head, length, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);
            case "image/gif" -> startsWith(head, length, 0x47, 0x49, 0x46, 0x38);
            case "application/pdf" -> startsWith(head, length, 0x25, 0x50, 0x44, 0x46);
            case "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" ->
                    startsWith(head, length, 0x50, 0x4B, 0x03, 0x04);
            default -> false;
        };
    }

    private static boolean startsWith(byte[] head, int length, int... expected) {
        if (length < expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((head[i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }
}
