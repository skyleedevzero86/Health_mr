package com.sleekydz86.emrclinical;

import com.sleekydz86.emrclinical.prescription.dur.service.DurCsvReader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DurCsvReaderTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("cp949 한글 파일을 읽고 따옴표 안의 쉼표를 값으로 처리한다")
    void readsKoreanLegacyFileWithQuotedComma() throws IOException {
        // given
        Path file = tempDir.resolve("legacy.csv");
        String content = "제품명,금기사유\n\"약품,가\",\"함께 쓰면 \"\"안 됩니다\"\"\"\n";
        Files.write(file, content.getBytes(Charset.forName("MS949")));

        // when
        Map<String, String> row;
        try (DurCsvReader reader = DurCsvReader.open(file)) {
            row = reader.next();
        }

        // then
        assertThat(row.get("제품명")).isEqualTo("약품,가");
        assertThat(row.get("금기사유")).isEqualTo("함께 쓰면 \"안 됩니다\"");
    }

    @Test
    @DisplayName("UTF-8 BOM 파일은 UTF-8로 읽고 첫 열 이름에서 BOM을 뺀다")
    void readsUtf8BomFile() throws IOException {
        // given
        Path file = tempDir.resolve("utf8.csv");
        byte[] bom = new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
        byte[] body = "코드,이름\n1,가나다\n".getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, bytes, 0, bom.length);
        System.arraycopy(body, 0, bytes, bom.length, body.length);
        Files.write(file, bytes);

        // when
        Map<String, String> row;
        try (DurCsvReader reader = DurCsvReader.open(file)) {
            row = reader.next();
        }

        // then
        assertThat(row.get("코드")).isEqualTo("1");
        assertThat(row.get("이름")).isEqualTo("가나다");
    }

    @Test
    @DisplayName("따옴표 안에서 줄이 바뀌어도 한 행으로 읽는다")
    void readsQuotedNewline() throws IOException {
        // given
        Path file = tempDir.resolve("multiline.csv");
        Files.write(file, "코드,설명\n1,\"첫째 줄\n둘째 줄\"\n2,끝\n".getBytes(Charset.forName("MS949")));

        // when
        Map<String, String> first;
        Map<String, String> second;
        Map<String, String> third;
        try (DurCsvReader reader = DurCsvReader.open(file)) {
            first = reader.next();
            second = reader.next();
            third = reader.next();
        }

        // then
        assertThat(first.get("설명")).isEqualTo("첫째 줄\n둘째 줄");
        assertThat(second.get("코드")).isEqualTo("2");
        assertThat(third).isNull();
    }

    @Test
    @DisplayName("열이 모자란 행은 빈 값으로 채운다")
    void padsShortRows() throws IOException {
        // given
        Path file = tempDir.resolve("short.csv");
        Files.write(file, "가,나,다\n1,2\n".getBytes(Charset.forName("MS949")));

        // when
        Map<String, String> row;
        try (DurCsvReader reader = DurCsvReader.open(file)) {
            row = reader.next();
        }

        // then
        assertThat(row.get("다")).isEmpty();
    }
}
