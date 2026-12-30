package com.sleekydz86.care.signature.service;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SignatureImageTest {

    @Test
    @DisplayName("정상 서명은 투명한 배경과 획이 그대로 남는다")
    void keepsTransparentBackgroundAndInk() throws Exception {
        // given
        byte[] source = image(400, 150, "png", null, true);

        // when
        BufferedImage cleaned = ImageIO.read(new ByteArrayInputStream(SignatureImage.clean(encode(source))));

        // then
        assertThat(cleaned.getWidth()).isEqualTo(400);
        assertThat(cleaned.getRGB(0, 0) >>> 24).isZero();
        assertThat(cleaned.getRGB(100, 75)).isEqualTo(Color.BLACK.getRGB());
    }

    @Test
    @DisplayName("그림에 딸린 글자 정보는 다시 저장하면서 빠진다")
    void dropsTextMetadata() throws Exception {
        // given
        byte[] source = withText(image(400, 150, "png", null, true), "Comment\0GPS 37.5 127.0");
        assertThat(new String(source, StandardCharsets.ISO_8859_1)).contains("GPS 37.5");

        // when
        byte[] cleaned = SignatureImage.clean(encode(source));

        // then
        assertThat(new String(cleaned, StandardCharsets.ISO_8859_1)).doesNotContain("GPS 37.5");
    }

    @Test
    @DisplayName("빈 그림과 흰 그림은 거절한다")
    void refusesBlankImage() throws Exception {
        // given
        byte[] transparent = image(400, 150, "png", null, false);
        byte[] white = image(400, 150, "png", Color.WHITE, false);

        // when then
        refused(encode(transparent), "비어 있는 서명");
        refused(encode(white), "비어 있는 서명");
    }

    @Test
    @DisplayName("PNG 가 아니거나 깨졌거나 너무 큰 그림은 거절한다")
    void refusesWrongFiles() throws Exception {
        // given
        byte[] png = image(400, 150, "png", null, true);

        // when then
        refused(null, "필요합니다");
        refused("###", "형식");
        refused(encode(image(400, 150, "jpg", Color.WHITE, true)), "PNG");
        refused(encode("<svg/>".getBytes(StandardCharsets.UTF_8)), "PNG");
        refused(encode(Arrays.copyOf(png, 40)), "읽을 수 없습니다");
        refused(encode(image(2001, 10, "png", null, true)), "2000");
        refused(encode(new byte[SignatureImage.MAX_BYTES + 1]), "300KB");
        refused("A".repeat(410_001), "300KB");
    }

    private static void refused(String base64, String message) {
        assertThatThrownBy(() -> SignatureImage.clean(base64)).isInstanceOf(ValidationException.class)
                .hasMessageContaining(message);
    }

    private static String encode(byte[] content) {
        return Base64.getEncoder().encodeToString(content);
    }

    private static byte[] image(int width, int height, String format, Color background, boolean ink) throws IOException {
        BufferedImage image = new BufferedImage(width, height,
                format.equals("png") ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D pen = image.createGraphics();
        if (background != null) {
            pen.setColor(background);
            pen.fillRect(0, 0, width, height);
        }
        if (ink) {
            pen.setColor(Color.BLACK);
            pen.fillRect(width / 8, height / 2 - 3, width / 2, 6);
        }
        pen.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    private static byte[] withText(byte[] png, String text) {
        byte[] body = ("tEXt" + text).getBytes(StandardCharsets.ISO_8859_1);
        CRC32 crc = new CRC32();
        crc.update(body);
        int afterHeader = 33;
        return ByteBuffer.allocate(png.length + body.length + 8).put(png, 0, afterHeader)
                .putInt(body.length - 4).put(body).putInt((int) crc.getValue())
                .put(png, afterHeader, png.length - afterHeader).array();
    }
}
