package com.sleekydz86.fhir.hl7v2.mllp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MllpFramingTest {

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] frame(String message) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MllpFraming.write(out, message);
        return out.toByteArray();
    }

    @Test
    @DisplayName("한글이 든 메시지를 감싸고 다시 읽으면 같은 문자열이다")
    void roundTripKeepsKorean() throws Exception {
        // given
        String message = "MSH|^~\\&|A\rPID|1||1^^^X||홍길동\r";

        // when
        String read = MllpFraming.read(new ByteArrayInputStream(frame(message)), 1000);

        // then
        assertThat(read).isEqualTo(message);
    }

    @Test
    @DisplayName("감싸기는 시작 0x0B와 끝 0x1C 0x0D를 붙인다")
    void frameBytes() throws Exception {
        // given when
        byte[] framed = frame("ab");

        // then
        assertThat(framed).containsExactly(0x0B, 'a', 'b', 0x1C, 0x0D);
    }

    @Test
    @DisplayName("본문에 0x0B나 0x1C가 있으면 쓰지 않고 거부한다")
    void writeRejectsControlBytes() {
        // given
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // when then
        assertThatThrownBy(() -> MllpFraming.write(out, "a\u000Bb")).isInstanceOf(MllpProtocolException.class);
        assertThatThrownBy(() -> MllpFraming.write(out, "a\u001Cb")).isInstanceOf(MllpProtocolException.class);
        assertThat(out.size()).isZero();
    }

    @Test
    @DisplayName("아무 바이트도 없이 닫히면 null이다")
    void cleanEofIsNull() throws Exception {
        // given when then
        assertThat(MllpFraming.read(new ByteArrayInputStream(new byte[0]), 1000)).isNull();
    }

    @Test
    @DisplayName("한 연결에서 두 메시지를 차례로 읽는다")
    void readsTwoFramesInSequence() throws Exception {
        // given
        ByteArrayOutputStream both = new ByteArrayOutputStream();
        both.write(frame("one"));
        both.write(frame("two"));
        ByteArrayInputStream in = new ByteArrayInputStream(both.toByteArray());

        // when then
        assertThat(MllpFraming.read(in, 100)).isEqualTo("one");
        assertThat(MllpFraming.read(in, 100)).isEqualTo("two");
        assertThat(MllpFraming.read(in, 100)).isNull();
    }

    @Test
    @DisplayName("시작 바이트가 아닌 것으로 시작하면 거부한다")
    void rejectsGarbageStart() {
        // given when then
        assertThatThrownBy(() -> MllpFraming.read(new ByteArrayInputStream(bytes("MSH|")), 100))
                .isInstanceOf(MllpProtocolException.class);
    }

    @Test
    @DisplayName("메시지 도중에 끊기면 거부한다")
    void rejectsTruncatedFrame() {
        // given
        byte[] cut = new byte[]{0x0B, 'a', 'b'};

        // when then
        assertThatThrownBy(() -> MllpFraming.read(new ByteArrayInputStream(cut), 100))
                .isInstanceOf(MllpProtocolException.class);
    }

    @Test
    @DisplayName("끝 바이트 뒤에 CR이 없으면 거부한다")
    void rejectsMissingTrailer() {
        // given
        byte[] bad = new byte[]{0x0B, 'a', 0x1C, 'x'};

        // when then
        assertThatThrownBy(() -> MllpFraming.read(new ByteArrayInputStream(bad), 100))
                .isInstanceOf(MllpProtocolException.class);
    }

    @Test
    @DisplayName("끝 바이트 뒤에서 끊겨도 거부한다")
    void rejectsEofAfterEnd() {
        // given
        byte[] bad = new byte[]{0x0B, 'a', 0x1C};

        // when then
        assertThatThrownBy(() -> MllpFraming.read(new ByteArrayInputStream(bad), 100))
                .isInstanceOf(MllpProtocolException.class);
    }

    @Test
    @DisplayName("최대 크기를 넘으면 끝까지 읽지 않고 거부한다")
    void rejectsOversize() {
        // given
        byte[] huge = new byte[1000];
        java.util.Arrays.fill(huge, (byte) 'A');
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x0B);
        out.writeBytes(huge);
        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());

        // when then
        assertThatThrownBy(() -> MllpFraming.read(in, 100)).isInstanceOf(MllpProtocolException.class);
        assertThat(in.available()).isGreaterThan(800);
    }

    @Test
    @DisplayName("메시지 안에 시작 바이트가 또 있으면 거부한다")
    void rejectsNestedStart() {
        // given
        byte[] bad = new byte[]{0x0B, 'a', 0x0B, 'b', 0x1C, 0x0D};

        // when then
        assertThatThrownBy(() -> MllpFraming.read(new ByteArrayInputStream(bad), 100))
                .isInstanceOf(MllpProtocolException.class);
    }

    @Test
    @DisplayName("UTF-8이 아닌 바이트는 대체 문자로 바꾸지 않고 거부한다")
    void rejectsInvalidUtf8() {
        // given
        byte[] bad = new byte[]{0x0B, (byte) 0xFF, (byte) 0xFE, 0x1C, 0x0D};

        // when then
        assertThatThrownBy(() -> MllpFraming.read(new ByteArrayInputStream(bad), 100))
                .isInstanceOf(MllpProtocolException.class);
    }

    @Test
    @DisplayName("무작위로 망가뜨린 입력 5000건은 정상 문자열이나 MllpProtocolException으로만 끝난다")
    void randomCorruptionNeverThrowsOtherExceptions() throws Exception {
        // given
        Random random = new Random(20261216L);
        byte[] good = frame("MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||홍길동\r");

        // when then
        for (int i = 0; i < 5000; i++) {
            byte[] mutated = good.clone();
            int changes = 1 + random.nextInt(4);
            for (int c = 0; c < changes; c++) {
                mutated[random.nextInt(mutated.length)] = (byte) random.nextInt(256);
            }
            int length = random.nextInt(4) == 0 ? random.nextInt(mutated.length + 1) : mutated.length;
            ByteArrayInputStream in = new ByteArrayInputStream(mutated, 0, length);
            try {
                MllpFraming.read(in, 300);
            } catch (MllpProtocolException expected) {
                continue;
            }
        }
    }
}
