package com.sleekydz86.emrclinical;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.emrclinical.prescription.dto.ContraindicationCheckResult;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckResult;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckStatus;
import com.sleekydz86.emrclinical.prescription.dur.dto.ContraindicationPage;
import com.sleekydz86.emrclinical.prescription.dur.service.ContraindicationQueryService;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionSafetyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
class PrescriptionContraindicationIntegrationTest {

    @Autowired
    private DurImportService durImportService;

    @Autowired
    private PrescriptionSafetyService safetyService;

    @Autowired
    private ContraindicationQueryService queryService;

    @Autowired
    private JdbcTemplate jdbc;

    @TempDir
    Path tempDir;

    @BeforeEach
    void importSmallFiles() throws IOException {
        jdbc.update("DELETE FROM dur_contraindication");
        jdbc.update("DELETE FROM drug_code_mapping");
        ReflectionTestUtils.setField(durImportService, "directoryPath", tempDir.toString());
        Files.write(tempDir.resolve("건강보험심사평가원_약가마스터_의약품표준코드_20261130.csv"),
                ("한글상품명,품목기준코드,제품코드(개정후),취소일자\n"
                        + "가약,200000001,644000001,\n"
                        + "나약,200000002,55000002,\n"
                        + "다약,200000003,644000003,\n").getBytes(Charset.forName("MS949")));
        Files.write(tempDir.resolve("한국의약품안전관리원_병용금기약물_20260731.csv"),
                ("제품코드A,제품코드B,제품명A,제품명B,고시번호,고시적용일,금기사유\n"
                        + "644000001,55000002,가약,나약,2026001,2026-07-01,함께 쓰면 안 됩니다\n").getBytes(Charset.forName("MS949")));
        durImportService.importAll();
    }

    @Test
    @DisplayName("가져온 표로 품목기준코드 두 개의 병용금기를 찾는다 앞 0을 붙인 코드도 이어진다")
    void findsContraindicationFromImportedTables() {
        // given
        List<String> drugCodes = List.of("200000001", "200000002");

        // when
        SafetyCheckResult result = safetyService.check(drugCodes);

        // then
        assertThat(result.getContraindication().getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        assertThat(result.getContraindication().getNotices()).hasSize(1);
        assertThat(result.getContraindication().getNotices().get(0).getReason()).isEqualTo("함께 쓰면 안 됩니다");
        assertThat(result.getContraindication().getUnverifiedDrugCodes()).isEmpty();
    }

    @Test
    @DisplayName("금기가 없는 조합은 안내가 없고 표에 없는 약은 확인 불가로 남는다")
    void noNoticeForSafeCombinationAndUnknownDrug() {
        // given
        List<String> drugCodes = List.of("200000001", "200000003", "299999999");

        // when
        SafetyCheckResult result = safetyService.check(drugCodes);

        // then
        assertThat(result.getContraindication().getNotices()).isEmpty();
        assertThat(result.getContraindication().getUnverifiedDrugCodes()).containsExactly("299999999");
    }

    @ParameterizedTest(name = "{0} 로 찾으면 {1}건")
    @CsvSource({"가약,1", "나약,1", "644000001,1", "55000002,1", "055000002,1", "다약,0", "가%약,0", "__,0"})
    @DisplayName("이름이나 제품 코드가 짝의 앞뒤 어느 쪽에 있어도 찾고 찾지 못하면 자료가 있는 상태의 없음으로 답한다")
    void searchesEitherSide(String keyword, int count) {
        // given when
        ContraindicationPage found = queryService.search(keyword, 0, 20);

        // then
        assertThat(found.dataLoaded()).isTrue();
        assertThat(found.content()).hasSize(count).allSatisfy(row -> {
            assertThat(List.of(row.productNameA(), row.productNameB())).containsExactly("가약", "나약");
            assertThat(row.reason()).isEqualTo("함께 쓰면 안 됩니다");
        });
    }

    @Test
    @DisplayName("자료를 들여놓지 않았으면 금기가 없다고 하지 않고 확인할 자료가 없다고 답한다")
    void missingDataIsNotSafe() {
        // given
        List<Map<String, Object>> kept = jdbc.queryForList("SELECT dur_id FROM dur_contraindication");
        jdbc.update("DELETE FROM dur_contraindication");

        // when
        ContraindicationPage found = queryService.search("가약", 0, 20);
        ContraindicationCheckResult checked = queryService.check(List.of("200000001", "200000002"));

        // then
        assertThat(kept).hasSize(1);
        assertThat(found.dataLoaded()).isFalse();
        assertThat(checked.getStatus()).isEqualTo(SafetyCheckStatus.UNAVAILABLE);
        assertThat(checked.getUnverifiedDrugCodes()).containsExactly("200000001", "200000002");
    }

    @Test
    @DisplayName("고른 약의 순서가 바뀌어도 같은 병용금기를 알리고 모르는 약은 따로 알린다")
    void checkIgnoresOrder() {
        // given when
        ContraindicationCheckResult forward = queryService.check(List.of("200000001", "200000002", "299999999"));
        ContraindicationCheckResult backward = queryService.check(List.of("200000002", "200000001"));

        // then
        assertThat(forward.getNotices()).hasSize(1);
        assertThat(backward.getNotices()).hasSize(1);
        assertThat(forward.getUnverifiedDrugCodes()).containsExactly("299999999");
    }

    @Test
    @DisplayName("너무 짧은 말과 큰 쪽과 하나뿐인 약은 찾지 않고 까닭을 알린다")
    void refusesUnclearQuestions() {
        // given when then
        for (Runnable wrong : List.<Runnable>of(() -> queryService.search("가", 0, 20), () -> queryService.search(" ", 0, 20),
                () -> queryService.search("가".repeat(101), 0, 20))) {
            assertThatThrownBy(wrong::run).isInstanceOf(ValidationException.class).hasMessageStartingWith("약 이름이나 제품 코드는");
        }
        assertThatThrownBy(() -> queryService.search("가약", 0, 101)).isInstanceOf(ValidationException.class).hasMessageStartingWith("쪽 번호는");
        assertThatThrownBy(() -> queryService.check(List.of("200000001", "200000001"))).isInstanceOf(ValidationException.class)
                .hasMessage("서로 다른 품목기준코드를 2개에서 20개까지 골라 주세요.");
    }
}
