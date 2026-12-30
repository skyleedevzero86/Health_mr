package com.sleekydz86.care.signature.service;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.upload.FileSignature;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

final class SignatureImage {

    static final int MAX_BYTES = 300 * 1024;
    static final int MAX_WIDTH = 2000;
    static final int MAX_HEIGHT = 1000;
    private static final int MAX_BASE64_CHARS = 410_000;
    private static final int MIN_INK_PIXELS = 50;

    private SignatureImage() {
    }

    static byte[] clean(String base64) {
        if (base64 == null || base64.isBlank()) {
            throw new ValidationException("서명 그림이 필요합니다.");
        }
        if (base64.length() > MAX_BASE64_CHARS) {
            throw new ValidationException("서명 그림은 300KB 이하여야 합니다.");
        }
        byte[] source;
        try {
            source = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new ValidationException("서명 그림 형식이 올바르지 않습니다.");
        }
        if (source.length > MAX_BYTES) {
            throw new ValidationException("서명 그림은 300KB 이하여야 합니다.");
        }
        if (!FileSignature.matches("image/png", source, source.length)) {
            throw new ValidationException("서명 그림은 PNG 여야 합니다.");
        }
        BufferedImage image = redraw(read(source));
        requireInk(image);
        byte[] cleaned = write(image);
        if (cleaned.length > MAX_BYTES) {
            throw new ValidationException("서명 그림은 300KB 이하여야 합니다.");
        }
        return cleaned;
    }

    private static BufferedImage read(byte[] source) {
        ImageReader reader = ImageIO.getImageReadersByFormatName("png").next();
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(source))) {
            reader.setInput(input, true, true);
            if (reader.getWidth(0) > MAX_WIDTH || reader.getHeight(0) > MAX_HEIGHT) {
                throw new ValidationException("서명 그림은 가로 2000 세로 1000 을 넘을 수 없습니다.");
            }
            return reader.read(0);
        } catch (ValidationException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new ValidationException("서명 그림을 읽을 수 없습니다.");
        } finally {
            reader.dispose();
        }
    }

    private static BufferedImage redraw(BufferedImage source) {
        BufferedImage image = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                image.setRGB(x, y, source.getRGB(x, y));
            }
        }
        return image;
    }

    private static void requireInk(BufferedImage image) {
        int ink = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int color = image.getRGB(x, y);
                int brightness = ((color >> 16 & 0xFF) * 299 + (color >> 8 & 0xFF) * 587 + (color & 0xFF) * 114) / 1000;
                if ((color >>> 24) > 100 && brightness < 170 && ++ink >= MIN_INK_PIXELS) {
                    return;
                }
            }
        }
        throw new ValidationException("비어 있는 서명은 등록할 수 없습니다.");
    }

    private static byte[] write(BufferedImage image) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("서명 그림을 다시 저장하지 못했습니다.", e);
        }
    }
}
