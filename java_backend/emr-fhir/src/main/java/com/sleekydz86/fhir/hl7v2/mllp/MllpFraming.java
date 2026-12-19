package com.sleekydz86.fhir.hl7v2.mllp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class MllpFraming {

    public static final int START = 0x0B;
    public static final int END = 0x1C;
    public static final int CR = 0x0D;

    private MllpFraming() {
    }

    public static void write(OutputStream out, String message) throws IOException {
        if (message.indexOf(START) >= 0 || message.indexOf(END) >= 0) {
            throw new MllpProtocolException("메시지 안에 프레임 제어 바이트가 있습니다.");
        }
        byte[] body = message.getBytes(StandardCharsets.UTF_8);
        byte[] framed = new byte[body.length + 3];
        framed[0] = START;
        System.arraycopy(body, 0, framed, 1, body.length);
        framed[framed.length - 2] = END;
        framed[framed.length - 1] = CR;
        out.write(framed);
        out.flush();
    }

    public static String read(InputStream in, int maxBytes) throws IOException {
        int first = in.read();
        if (first < 0) {
            return null;
        }
        if (first != START) {
            throw new MllpProtocolException("시작 바이트가 없습니다.");
        }
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        while (true) {
            int next = in.read();
            if (next < 0) {
                throw new MllpProtocolException("메시지 도중에 연결이 끊겼습니다.");
            }
            if (next == END) {
                break;
            }
            if (next == START) {
                throw new MllpProtocolException("메시지 안에 시작 바이트가 또 있습니다.");
            }
            if (body.size() >= maxBytes) {
                throw new MllpProtocolException("메시지가 너무 큽니다.");
            }
            body.write(next);
        }
        int trailer = in.read();
        if (trailer != CR) {
            throw new MllpProtocolException("끝 바이트 뒤에 CR이 없습니다.");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(body.toByteArray())).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            throw new MllpProtocolException("UTF-8이 아닌 메시지입니다.");
        }
    }
}
