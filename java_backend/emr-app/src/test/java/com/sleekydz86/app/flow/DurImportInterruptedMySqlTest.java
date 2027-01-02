package com.sleekydz86.app.flow;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledOnMySqlTarget
class DurImportInterruptedMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String PAIRS = "SELECT CONCAT(product_code_a, '-', product_code_b, '-', reason) FROM dur_contraindication ORDER BY dur_id";
    private static final String MAPPINGS = "SELECT CONCAT(item_seq, '-', product_code) FROM drug_code_mapping ORDER BY item_seq";
    private static final String WAITING = "SELECT id FROM information_schema.processlist WHERE db = DATABASE() AND info LIKE 'DELETE FROM dur_contraindication%'";

    @TempDir
    static Path directory;

    @Autowired
    private DurImportService imports;

    @Autowired
    private DataSource dataSource;

    @DynamicPropertySource
    static void files(DynamicPropertyRegistry registry) {
        registry.add("dur.import.directory-path", directory::toString);
    }

    private void files(int firstItem, String reason) throws IOException {
        StringBuilder mapping = new StringBuilder("한글상품명,품목기준코드,제품코드(개정후),취소일자\n");
        StringBuilder pairs = new StringBuilder("제품코드A,제품코드B,제품명A,제품명B,고시번호,고시적용일,금기사유\n");
        for (int i = firstItem; i < firstItem + 10; i++) {
            mapping.append("약,").append(200000000 + i).append(',').append(644000000 + i).append(",\n");
            pairs.append(644000000 + i).append(",655000000,가약,나약,2026001,2026-07-01,").append(reason).append('\n');
        }
        write("건강보험심사평가원_약가마스터_의약품표준코드_20261130.csv", mapping);
        write("한국의약품안전관리원_병용금기약물_20260731.csv", pairs);
    }

    private void write(String name, CharSequence content) throws IOException {
        Files.write(directory.resolve(name), content.toString().getBytes(Charset.forName("MS949")));
    }

    private long waitingImport() throws InterruptedException {
        long until = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < until) {
            List<Long> ids = jdbc.queryForList(WAITING, Long.class);
            if (!ids.isEmpty()) {
                return ids.getFirst();
            }
            Thread.sleep(50);
        }
        throw new AssertionError("자료를 바꾸는 중인 연결을 찾지 못했습니다.");
    }

    @Test
    @DisplayName("자료를 바꾸는 도중 데이터베이스 연결이 끊겨도 기존 자료가 그대로 남고 다시 하면 새 자료로 바뀐다")
    void interruptedImportKeepsPreviousData() throws Exception {
        // given
        jdbc.update("DELETE FROM dur_contraindication");
        jdbc.update("DELETE FROM drug_code_mapping");
        files(1, "예전 사유");
        imports.importAll();
        List<String> pairs = jdbc.queryForList(PAIRS, String.class);
        List<String> mappings = jdbc.queryForList(MAPPINGS, String.class);
        files(2, "새 사유");

        // when
        Throwable thrown;
        List<String> seenMeanwhile;
        try (Connection holder = dataSource.getConnection(); Statement statement = holder.createStatement()) {
            holder.setAutoCommit(false);
            statement.executeQuery("SELECT dur_id FROM dur_contraindication FOR UPDATE").close();
            CompletableFuture<Throwable> importing = CompletableFuture.supplyAsync(() -> catchThrowable(imports::importAll));
            long id = waitingImport();
            seenMeanwhile = jdbc.queryForList(MAPPINGS, String.class);
            jdbc.execute("KILL " + id);
            thrown = importing.get(20, java.util.concurrent.TimeUnit.SECONDS);
            holder.rollback();
        }

        // then
        assertThat(thrown).isNotNull();
        assertThat(pairs).hasSize(10).allMatch(pair -> pair.endsWith("예전 사유"));
        assertThat(seenMeanwhile).isEqualTo(mappings);
        assertThat(jdbc.queryForList(PAIRS, String.class)).isEqualTo(pairs);
        assertThat(jdbc.queryForList(MAPPINGS, String.class)).isEqualTo(mappings);

        // when
        imports.importAll();

        // then
        assertThat(jdbc.queryForList(PAIRS, String.class)).hasSize(10).allMatch(pair -> pair.endsWith("새 사유"));
        assertThat(jdbc.queryForList(MAPPINGS, String.class)).hasSize(10).contains("200000011-644000011").doesNotContain("200000001-644000001");
    }
}
