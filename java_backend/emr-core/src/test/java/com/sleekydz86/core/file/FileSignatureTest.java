package com.sleekydz86.core.file;

import com.sleekydz86.core.file.upload.FileSignature;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileSignatureTest {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Test
    void 선언한_형식과_파일_머리가_맞으면_통과한다() {
        assertTrue(FileSignature.matches("application/pdf", new byte[]{0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x37}, 8));
        assertTrue(FileSignature.matches("image/png", new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A}, 8));
        assertTrue(FileSignature.matches("image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0}, 8));
        assertTrue(FileSignature.matches("image/gif", new byte[]{0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0, 0}, 8));
        assertTrue(FileSignature.matches(XLSX, new byte[]{0x50, 0x4B, 0x03, 0x04, 0, 0, 0, 0}, 8));
    }

    @Test
    void 실행파일을_이미지나_문서로_선언하면_거부한다() {
        byte[] exe = new byte[]{0x4D, 0x5A, (byte) 0x90, 0x00, 0x03, 0, 0, 0};
        assertFalse(FileSignature.matches("image/png", exe, 8));
        assertFalse(FileSignature.matches("application/pdf", exe, 8));
        assertFalse(FileSignature.matches(XLSX, exe, 8));
    }

    @Test
    void 다른_형식의_머리를_가진_파일은_거부한다() {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x37};
        assertFalse(FileSignature.matches("image/jpeg", pdf, 8));
    }

    @Test
    void 너무_짧거나_형식이_없거나_허용_목록에_없으면_거부한다() {
        assertFalse(FileSignature.matches("application/pdf", new byte[]{0x25, 0x50}, 2));
        assertFalse(FileSignature.matches(null, new byte[8], 8));
        assertFalse(FileSignature.matches("text/html", "<html>".getBytes(), 6));
    }
}
