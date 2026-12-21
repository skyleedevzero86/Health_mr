package com.sleekydz86.core.file;

import com.sleekydz86.core.file.upload.FileSignature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileSignatureTest {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Test
    @DisplayName("선언한 형식과 파일 머리가 맞으면 통과한다")
    void acceptsWhenDeclaredTypeMatchesFileHeader() {
        // given
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x37};
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] jpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0};
        byte[] gif = new byte[]{0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0, 0};
        byte[] xlsx = new byte[]{0x50, 0x4B, 0x03, 0x04, 0, 0, 0, 0};

        // when
        boolean pdfMatches = FileSignature.matches("application/pdf", pdf, 8);
        boolean pngMatches = FileSignature.matches("image/png", png, 8);
        boolean jpegMatches = FileSignature.matches("image/jpeg", jpeg, 8);
        boolean gifMatches = FileSignature.matches("image/gif", gif, 8);
        boolean xlsxMatches = FileSignature.matches(XLSX, xlsx, 8);

        // then
        assertTrue(pdfMatches);
        assertTrue(pngMatches);
        assertTrue(jpegMatches);
        assertTrue(gifMatches);
        assertTrue(xlsxMatches);
    }

    @Test
    @DisplayName("실행파일을 이미지나 문서로 선언하면 거부한다")
    void rejectsExecutableDeclaredAsImageOrDocument() {
        // given
        byte[] exe = new byte[]{0x4D, 0x5A, (byte) 0x90, 0x00, 0x03, 0, 0, 0};

        // when
        boolean asPng = FileSignature.matches("image/png", exe, 8);
        boolean asPdf = FileSignature.matches("application/pdf", exe, 8);
        boolean asXlsx = FileSignature.matches(XLSX, exe, 8);

        // then
        assertFalse(asPng);
        assertFalse(asPdf);
        assertFalse(asXlsx);
    }

    @Test
    @DisplayName("다른 형식의 머리를 가진 파일은 거부한다")
    void rejectsFileWithHeaderOfDifferentType() {
        // given
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x37};

        // when
        boolean matches = FileSignature.matches("image/jpeg", pdf, 8);

        // then
        assertFalse(matches);
    }

    @Test
    @DisplayName("너무 짧거나 형식이 없거나 허용 목록에 없으면 거부한다")
    void rejectsTooShortMissingTypeOrUnlistedType() {
        // given
        byte[] tooShort = new byte[]{0x25, 0x50};

        // when
        boolean shortMatches = FileSignature.matches("application/pdf", tooShort, 2);
        boolean nullTypeMatches = FileSignature.matches(null, new byte[8], 8);
        boolean unlistedMatches = FileSignature.matches("text/html", "<html>".getBytes(), 6);

        // then
        assertFalse(shortMatches);
        assertFalse(nullTypeMatches);
        assertFalse(unlistedMatches);
    }
}
