package com.sleekydz86.fhir.hl7v2;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Hl7v2CodecTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 16, 16, 30, 5);

    private static Hl7v2AdtData sample(String name, String eventType) {
        return new Hl7v2AdtData("MSG0001", eventType, "HEALTH_MR", "HOSPITAL", NOW, "1001", name,
                LocalDate.of(1990, 1, 2), "M", "O", "내과외래", "V-77");
    }

    @Test
    @DisplayName("ADT A04 메시지를 만들고 다시 읽으면 같은 값이 나온다")
    void roundTrip() {
        // given
        Hl7v2AdtData data = sample("홍길동", "A04");

        // when
        String message = Hl7v2AdtCodec.build(data, "RECV", "FAC");
        Hl7v2AdtData read = Hl7v2AdtCodec.read(message);

        // then
        assertThat(message).startsWith("MSH|^~\\&|HEALTH_MR|HOSPITAL|RECV|FAC|20261216163005||ADT^A04^ADT_A01|MSG0001|P|2.5.1\r");
        assertThat(message).contains("\rEVN|A04|20261216163005\r").contains("\rPID|1||1001^^^HEALTH_MR^MR||홍길동||19900102|M\r");
        assertThat(read).isEqualTo(data);
    }

    @Test
    @DisplayName("구분 문자가 들어간 이름도 이스케이프되어 그대로 돌아온다")
    void escapesSpecialCharacters() {
        // given
        String name = "김|이^박&최~정\\한";

        // when
        String message = Hl7v2AdtCodec.build(sample(name, "A01"), "R", "F");
        Hl7v2AdtData read = Hl7v2AdtCodec.read(message);

        // then
        assertThat(message).contains("김\\F\\이\\S\\박\\T\\최\\R\\정\\E\\한");
        assertThat(read.patientName()).isEqualTo(name);
    }

    @Test
    @DisplayName("줄바꿈이 CR이나 LF나 CRLF여도 같게 읽고 MLLP 감싸기도 벗겨 낸다")
    void toleratesLineEndingsAndFraming() {
        // given
        String base = Hl7v2AdtCodec.build(sample("홍길동", "A04"), "R", "F");
        String lf = base.replace("\r", "\n");
        String crlf = base.replace("\r", "\r\n");
        String framed = "\u000B" + base + "\u001C\r";

        // when then
        assertThat(Hl7v2AdtCodec.read(lf)).isEqualTo(Hl7v2AdtCodec.read(base));
        assertThat(Hl7v2AdtCodec.read(crlf)).isEqualTo(Hl7v2AdtCodec.read(base));
        assertThat(Hl7v2AdtCodec.read(framed)).isEqualTo(Hl7v2AdtCodec.read(base));
    }

    @Test
    @DisplayName("반복 필드와 비어 있는 선택 필드가 있어도 읽는다")
    void readsRepetitionsAndEmptyOptionalFields() {
        // given
        String raw = "MSH|^~\\&|APP|FAC|R|F|20261216163005||ADT^A04|C1|P|2.5.1\r"
                + "PID|1||77^^^X^MR~88^^^Y^MR||이순신||||\r";

        // when
        Hl7v2AdtData read = Hl7v2AdtCodec.read(raw);

        // then
        assertThat(read.patientNo()).isEqualTo("77");
        assertThat(read.birthDate()).isNull();
        assertThat(read.gender()).isEqualTo("U");
        assertThat(read.patientClass()).isEqualTo("O");
    }

    @Test
    @DisplayName("주민번호나 연락처 필드는 만든 메시지 어디에도 없다")
    void noSensitiveFieldsInOutput() {
        // given when
        String message = Hl7v2AdtCodec.build(sample("홍길동", "A04"), "R", "F");

        // then
        String pid = message.lines().filter(l -> l.startsWith("PID")).findFirst().orElseThrow();
        String[] fields = pid.split("\\|", -1);
        assertThat(fields.length).as("PID-13 연락처와 PID-19 주민번호 칸이 없어야 한다").isLessThanOrEqualTo(9);
        assertThat(message).doesNotContainPattern("\\d{6}-\\d{7}").doesNotContainPattern("01\\d-\\d{3,4}-\\d{4}");
    }

    @Test
    @DisplayName("필수값이 모두 빠지면 오류가 한꺼번에 모여서 나온다")
    void collectsAllValidationErrors() {
        // given
        String raw = "MSH|^~\\&|APP|FAC|R|F|2026||ADT^A04||P|2.5.1\r"
                + "PID|1||||||20269999|X\r"
                + "PV1|1|Z\r";

        // when then
        assertThatThrownBy(() -> Hl7v2AdtCodec.read(raw))
                .isInstanceOfSatisfying(Hl7v2Exception.class, e -> {
                    assertThat(e.getKind()).isEqualTo(Hl7v2Exception.Kind.INVALID);
                    assertThat(e.getErrors()).extracting(x -> x.segment() + "-" + x.field())
                            .contains("MSH-10", "MSH-7", "PID-3", "PID-5", "PID-7", "PID-8", "PV1-2");
                });
    }

    @Test
    @DisplayName("존재하지 않는 날짜와 미래 생년월일은 거부된다")
    void rejectsImpossibleDates() {
        // given
        String feb30 = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||가||20260230|M\r";
        String future = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||가||29990101|M\r";

        // when then
        assertThatThrownBy(() -> Hl7v2AdtCodec.read(feb30)).isInstanceOf(Hl7v2Exception.class);
        assertThatThrownBy(() -> Hl7v2AdtCodec.read(future)).isInstanceOf(Hl7v2Exception.class);
    }

    @Test
    @DisplayName("지원하지 않는 메시지 종류는 거절되고 제어 번호가 응답에 실린다")
    void unsupportedTypeIsRejected() {
        // given
        String raw = "MSH|^~\\&|A|F|R|F|20261216163005||ORM^O01|CTRL-9|P|2.5.1\rPID|1||1^^^X||가\r";

        // when
        Hl7v2Exception failure = catchFailure(raw);
        String ack = Hl7v2Ack.forFailure(failure, "ACK-1", NOW);

        // then
        assertThat(failure.getKind()).isEqualTo(Hl7v2Exception.Kind.UNSUPPORTED);
        assertThat(ack).contains("MSA|AR|CTRL-9|");
    }

    @Test
    @DisplayName("검증 실패는 AE 응답이고 성공은 AA 응답이며 원본 제어 번호를 되돌려 준다")
    void ackCodes() {
        // given
        String bad = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|CTRL-5|P|2.5.1\rPID|1||||||19900101|M\r";

        // when
        String ae = Hl7v2Ack.forFailure(catchFailure(bad), "ACK-2", NOW);
        String aa = Hl7v2Ack.accept("MSG0001", "ACK-3", NOW);

        // then
        assertThat(ae).contains("MSA|AE|CTRL-5|PID-3 REQUIRED; PID-5 REQUIRED");
        assertThat(aa).contains("|ACK|ACK-3|P|2.5.1\r").contains("MSA|AA|MSG0001");
        assertThat(Hl7v2Message.parse(aa).segment("MSA").field(1)).isEqualTo("AA");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "PID|1||1", "MSH", "MSH|^~", "MSH|^~\\&", "XYZ|^~\\&|A",
            "MSH|^~\\&\rpid|1", "MSH|aa|", "MSH|^^\\&|A|F|R|F|20261216163005||ADT^A04|C|P|2.5.1\r"})
    @DisplayName("깨진 메시지는 항상 MALFORMED 예외가 되고 다른 예외는 나오지 않는다")
    void malformedInputsFailCleanly(String raw) {
        // given when then
        assertThatThrownBy(() -> Hl7v2AdtCodec.read(raw))
                .isInstanceOfSatisfying(Hl7v2Exception.class,
                        e -> assertThat(e.getKind()).isEqualTo(Hl7v2Exception.Kind.MALFORMED));
    }

    @Test
    @DisplayName("닫히지 않은 이스케이프는 거부된다")
    void unterminatedEscape() {
        // given
        String raw = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||가\\F나\r";

        // when then
        assertThatThrownBy(() -> Hl7v2AdtCodec.read(raw)).isInstanceOf(Hl7v2Exception.class);
    }

    @Test
    @DisplayName("너무 큰 메시지는 읽기 전에 거부된다")
    void oversizedMessageRejected() {
        // given
        String huge = "MSH|^~\\&|" + "A".repeat(Hl7v2Message.MAX_CHARS);

        // when then
        assertThatThrownBy(() -> Hl7v2Message.parse(huge))
                .isInstanceOfSatisfying(Hl7v2Exception.class,
                        e -> assertThat(e.getKind()).isEqualTo(Hl7v2Exception.Kind.MALFORMED));
    }

    @Test
    @DisplayName("무작위로 망가뜨린 메시지 2000개가 모두 HL7 예외나 정상 결과로만 끝난다")
    void randomCorruptionNeverCrashes() {
        // given
        String base = Hl7v2AdtCodec.build(sample("홍길동", "A04"), "R", "F");
        Random random = new Random(42);
        String alphabet = "|^~\\&\r\nMSHPIDV1 가A0\u000B\u001C";

        // when then
        for (int i = 0; i < 2000; i++) {
            StringBuilder text = new StringBuilder(base);
            int edits = 1 + random.nextInt(6);
            for (int e = 0; e < edits && text.length() > 0; e++) {
                int pos = random.nextInt(text.length());
                switch (random.nextInt(3)) {
                    case 0 -> text.deleteCharAt(pos);
                    case 1 -> text.insert(pos, alphabet.charAt(random.nextInt(alphabet.length())));
                    default -> text.setCharAt(pos, alphabet.charAt(random.nextInt(alphabet.length())));
                }
            }
            String mutated = text.toString();
            try {
                Hl7v2AdtCodec.read(mutated);
            } catch (Hl7v2Exception expected) {
                assertThat(expected.getKind()).isNotNull();
            }
        }
    }

    @Test
    @DisplayName("지원하지 않는 이벤트로는 메시지를 만들 수 없다")
    void cannotBuildUnsupportedEvent() {
        // given when then
        assertThatThrownBy(() -> Hl7v2AdtCodec.build(sample("홍길동", "A40"), "R", "F"))
                .isInstanceOf(Hl7v2Exception.class);
    }

    @Test
    @DisplayName("이름에 줄바꿈과 제어 문자가 있어도 가짜 세그먼트가 생기지 않는다")
    void newlineInNameCannotInjectSegments() {
        // given
        Hl7v2AdtData data = sample("홍\rPID|1||999^^^X||가짜\n\u000B\u001C끝", "A04");

        // when
        String message = Hl7v2AdtCodec.build(data, "R", "F");
        Hl7v2AdtData read = Hl7v2AdtCodec.read(message);

        // then
        assertThat(message.split("\r")).hasSize(4);
        assertThat(message).doesNotContain("\u000B").doesNotContain("\u001C").doesNotContain("\n");
        assertThat(read.patientNo()).isEqualTo("1001");
        assertThat(read.patientName()).startsWith("홍 PID");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\rMSH", "\rMSH|x", "\rMSH|^~", "\rMSH|^~\\"})
    @DisplayName("두 번째 MSH 줄이 짧거나 잘려도 MALFORMED 예외로만 끝난다")
    void shortSecondMshFailsCleanly(String tail) {
        // given
        String raw = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1" + tail;

        // when then
        assertThatThrownBy(() -> Hl7v2AdtCodec.read(raw))
                .isInstanceOfSatisfying(Hl7v2Exception.class,
                        e -> assertThat(e.getKind()).isEqualTo(Hl7v2Exception.Kind.MALFORMED));
    }

    @Test
    @DisplayName("존재하지 않는 발신 시각과 너무 긴 제어 번호는 검증 오류가 되고 응답에는 20자까지만 실린다")
    void rejectsImpossibleSentTimeAndLongControlId() {
        // given
        String longId = "X".repeat(5000);
        String raw = "MSH|^~\\&|A|F|R|F|20260231120000||ADT^A04|" + longId + "|P|2.5.1\rPID|1||1^^^X||가|||M\r";

        // when
        Hl7v2Exception failure = catchFailure(raw);
        String ack = Hl7v2Ack.forFailure(failure, "ACK-9", NOW);

        // then
        assertThat(failure.getErrors()).extracting(x -> x.segment() + "-" + x.field()).contains("MSH-7", "MSH-10");
        assertThat(ack.length()).isLessThan(300);
        assertThat(ack).contains("MSA|AE|" + "X".repeat(20) + "|");
    }

    @Test
    @DisplayName("허용되지 않은 성별 코드나 환자 구분으로는 메시지를 만들 수 없다")
    void buildRejectsFreeTextCodes() {
        // given
        Hl7v2AdtData badGender = new Hl7v2AdtData("C1", "A04", "A", "F", NOW, "1", "가", null, "M|X", "O", "", "");
        Hl7v2AdtData badClass = new Hl7v2AdtData("C1", "A04", "A", "F", NOW, "1", "가", null, "M", "O\rPID|", "", "");

        // when then
        assertThatThrownBy(() -> Hl7v2AdtCodec.build(badGender, "R", "F")).isInstanceOf(Hl7v2Exception.class);
        assertThatThrownBy(() -> Hl7v2AdtCodec.build(badClass, "R", "F")).isInstanceOf(Hl7v2Exception.class);
    }

    private static Hl7v2Exception catchFailure(String raw) {
        try {
            Hl7v2AdtCodec.read(raw);
        } catch (Hl7v2Exception e) {
            return e;
        }
        throw new AssertionError("예외가 나야 합니다");
    }
}
