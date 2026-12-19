package com.sleekydz86.emrclinical;

import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckResult;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckStatus;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionSafetyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
class PrescriptionContraindicationIntegrationTest {

    @Autowired
    private DurImportService durImportService;

    @Autowired
    private PrescriptionSafetyService safetyService;

    @TempDir
    Path tempDir;

    @BeforeEach
    void importSmallFiles() throws IOException {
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
}
