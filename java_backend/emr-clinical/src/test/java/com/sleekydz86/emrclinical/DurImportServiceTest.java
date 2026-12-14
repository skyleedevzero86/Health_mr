package com.sleekydz86.emrclinical;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.emrclinical.prescription.dur.controller.DurImportController;
import com.sleekydz86.emrclinical.prescription.dur.entity.DrugCodeMappingEntity;
import com.sleekydz86.emrclinical.prescription.dur.entity.DurContraindicationEntity;
import com.sleekydz86.emrclinical.prescription.dur.repository.DrugCodeMappingRepository;
import com.sleekydz86.emrclinical.prescription.dur.repository.DurContraindicationRepository;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportResult;
import com.sleekydz86.emrclinical.prescription.dur.service.DurImportService;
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
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
class DurImportServiceTest {

    private static final String MAPPING_FILE = "건강보험심사평가원_약가마스터_의약품표준코드_20261130.csv";
    private static final String CONTRAINDICATION_FILE = "한국의약품안전관리원_병용금기약물_20260731.csv";
    private static final String MAPPING_HEADER = "한글상품명,품목기준코드,제품코드(개정후),취소일자\n";
    private static final String CONTRAINDICATION_HEADER =
            "성분명A,제품코드A,제품명A,성분명B,제품코드B,제품명B,고시번호,고시적용일,금기사유\n";

    @Autowired
    private DurImportService durImportService;

    @Autowired
    private DrugCodeMappingRepository mappingRepository;

    @Autowired
    private DurContraindicationRepository contraindicationRepository;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(durImportService, "directoryPath", tempDir.toString());
    }

    private void write(String fileName, String content) throws IOException {
        Files.write(tempDir.resolve(fileName), content.getBytes(Charset.forName("MS949")));
    }

    private void writeDefaultFiles() throws IOException {
        write(MAPPING_FILE, MAPPING_HEADER
                + "가약,200000001,644000001,\n"
                + "가약 포장2,200000001,644000001,2026-01-01\n"
                + "나약,200000002,55000002,2026-02-02\n"
                + "다약,200000003,,\n"
                + "라약,20000004,644000004,\n");
        write(CONTRAINDICATION_FILE, CONTRAINDICATION_HEADER
                + "가성분,644000001,가약,나성분,55000002,나약,2026001,2026-07-01,\"함께 쓰면 안 됩니다\"\n"
                + "가성분,644000001,가약,마성분,644000009,마약,2026002,2026-07-02,병용 금기\n"
                + "가성분,abc,가약,나성분,644000001,가약,2026003,2026-07-03,잘못된 코드\n");
    }

    @Test
    @DisplayName("두 파일을 가져오면 건수와 건너뛴 행 수가 맞다")
    void importCountsMatch() throws IOException {
        // given
        writeDefaultFiles();

        // when
        DurImportResult result = durImportService.importAll();

        // then
        assertThat(result.getMappingFile()).isEqualTo(MAPPING_FILE);
        assertThat(result.getMappingRowsRead()).isEqualTo(5);
        assertThat(result.getMappingPairs()).isEqualTo(2);
        assertThat(result.getMappingSkippedNoProductCode()).isEqualTo(1);
        assertThat(result.getMappingSkippedInvalid()).isEqualTo(1);
        assertThat(result.getContraindicationFile()).isEqualTo(CONTRAINDICATION_FILE);
        assertThat(result.getContraindicationRowsRead()).isEqualTo(3);
        assertThat(result.getContraindicationInserted()).isEqualTo(2);
        assertThat(result.getContraindicationSkippedInvalid()).isEqualTo(1);
        assertThat(result.getPaddedCodes()).isEqualTo(1);
    }

    @Test
    @DisplayName("8자리 제품코드는 앞에 0을 붙여 저장하고 원본 값도 남긴다")
    void padsEightDigitProductCodes() throws IOException {
        // given
        writeDefaultFiles();

        // when
        durImportService.importAll();

        // then
        List<DurContraindicationEntity> rows = contraindicationRepository.findAll();
        DurContraindicationEntity padded = rows.stream()
                .filter(row -> "644000001".equals(row.getProductCodeA()) && "055000002".equals(row.getProductCodeB()))
                .findFirst().orElseThrow();
        assertThat(padded.getProductCodeBRaw()).isEqualTo("55000002");
        assertThat(padded.getReason()).isEqualTo("함께 쓰면 안 됩니다");
        assertThat(padded.getNoticeNo()).isEqualTo("2026001");
        assertThat(padded.getAppliedDate()).hasToString("2026-07-01");
    }

    @Test
    @DisplayName("같은 코드 쌍의 행이 여러 개면 한 번만 저장하고 모두 취소됐을 때만 취소로 본다")
    void mergesDuplicatePairs() throws IOException {
        // given
        writeDefaultFiles();

        // when
        durImportService.importAll();

        // then
        List<DrugCodeMappingEntity> rows = mappingRepository.findByItemSeqs(List.of("200000001", "200000002"));
        assertThat(rows).hasSize(2);
        DrugCodeMappingEntity first = rows.stream().filter(row -> "200000001".equals(row.getItemSeq())).findFirst().orElseThrow();
        DrugCodeMappingEntity second = rows.stream().filter(row -> "200000002".equals(row.getItemSeq())).findFirst().orElseThrow();
        assertThat(first.getProductCode()).isEqualTo("644000001");
        assertThat(first.isCancelled()).isFalse();
        assertThat(second.getProductCode()).isEqualTo("055000002");
        assertThat(second.isCancelled()).isTrue();
    }

    @Test
    @DisplayName("약품 코드 목록 안에서 병용금기 쌍을 찾는다")
    void findsPairsAmongCodes() throws IOException {
        // given
        writeDefaultFiles();
        durImportService.importAll();

        // when
        List<DurContraindicationEntity> both = contraindicationRepository.findPairsAmong(List.of("644000001", "055000002"));
        List<DurContraindicationEntity> none = contraindicationRepository.findPairsAmong(List.of("644000001", "999999999"));

        // then
        assertThat(both).hasSize(1);
        assertThat(both.get(0).getReason()).isEqualTo("함께 쓰면 안 됩니다");
        assertThat(none).isEmpty();
    }

    @Test
    @DisplayName("두 번 가져와도 건수가 늘지 않는다")
    void importIsRepeatable() throws IOException {
        // given
        writeDefaultFiles();
        durImportService.importAll();

        // when
        durImportService.importAll();

        // then
        assertThat(contraindicationRepository.count()).isEqualTo(2);
        assertThat(mappingRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("날짜가 다른 파일이 여러 개면 가장 최근 파일을 쓴다")
    void usesLatestFile() throws IOException {
        // given
        writeDefaultFiles();
        write("건강보험심사평가원_약가마스터_의약품표준코드_20260101.csv", MAPPING_HEADER + "옛약,300000001,644000099,\n");

        // when
        DurImportResult result = durImportService.importAll();

        // then
        assertThat(result.getMappingFile()).isEqualTo(MAPPING_FILE);
        assertThat(mappingRepository.findByItemSeqs(List.of("300000001"))).isEmpty();
    }

    @Test
    @DisplayName("파일이 없으면 업무 예외를 낸다")
    void failsWhenFileIsMissing() throws IOException {
        // given
        write(MAPPING_FILE, MAPPING_HEADER);

        // when
        Throwable thrown = catchThrowable(() -> durImportService.importAll());

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining("병용금기 파일");
    }

    @Test
    @DisplayName("폴더가 없으면 업무 예외를 낸다")
    void failsWhenDirectoryIsMissing() {
        // given
        ReflectionTestUtils.setField(durImportService, "directoryPath", tempDir.resolve("없는폴더").toString());

        // when
        Throwable thrown = catchThrowable(() -> durImportService.importAll());

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("필요한 열이 없으면 기존 데이터를 지우지 않고 실패한다")
    void failsWhenRequiredColumnIsMissing() throws IOException {
        // given
        writeDefaultFiles();
        durImportService.importAll();
        write(MAPPING_FILE, "한글상품명,품목기준코드\n가약,200000001\n");

        // when
        Throwable thrown = catchThrowable(() -> durImportService.importAll());

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining("필요한 열");
        assertThat(mappingRepository.count()).isEqualTo(2);
        assertThat(contraindicationRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("가져오기 실행 API는 관리자만 쓸 수 있다")
    void importEndpointIsAdminOnly() throws NoSuchMethodException {
        // given
        var method = DurImportController.class.getMethod("importDurFiles");

        // when
        AuthRole authRole = method.getAnnotation(AuthRole.class);

        // then
        assertThat(authRole).isNotNull();
        assertThat(authRole.value()).containsExactly("ADMIN");
    }
}
