package com.sleekydz86.emrclinical.prescription.dur.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Slf4j
@Service
public class DurImportService {

    private static final int BATCH_SIZE = 1000;
    private static final Pattern MAPPING_FILE = Pattern.compile("건강보험심사평가원_약가마스터_의약품표준코드_\\d{8}\\.csv");
    private static final Pattern CONTRAINDICATION_FILE = Pattern.compile("한국의약품안전관리원_병용금기약물_\\d{8}\\.csv");
    private static final Pattern NINE_DIGITS = Pattern.compile("\\d{9}");

    private static final String INSERT_MAPPING =
            "INSERT INTO drug_code_mapping (item_seq, product_code, cancelled) VALUES (?, ?, ?)";
    private static final String INSERT_CONTRAINDICATION =
            "INSERT INTO dur_contraindication (product_code_a, product_code_b, product_code_a_raw, product_code_b_raw, "
                    + "product_name_a, product_name_b, notice_no, applied_date, reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private final JdbcTemplate jdbcTemplate;

    @Value("${dur.import.directory-path:samples/data/병용금기약물}")
    private String directoryPath;

    public DurImportService(@Qualifier("mysqlDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Transactional
    public DurImportResult importAll() {
        Path directory = Paths.get(directoryPath);
        Path mappingFile = findLatest(directory, MAPPING_FILE, "약품 코드 연결 파일");
        Path contraindicationFile = findLatest(directory, CONTRAINDICATION_FILE, "병용금기 파일");

        MappingCounts mapping = importMapping(mappingFile);
        ContraindicationCounts contraindication = importContraindications(contraindicationFile);

        DurImportResult result = DurImportResult.builder()
                .mappingFile(mappingFile.getFileName().toString())
                .mappingRowsRead(mapping.rowsRead)
                .mappingPairs(mapping.pairs)
                .mappingSkippedNoProductCode(mapping.skippedNoProductCode)
                .mappingSkippedInvalid(mapping.skippedInvalid)
                .contraindicationFile(contraindicationFile.getFileName().toString())
                .contraindicationRowsRead(contraindication.rowsRead)
                .contraindicationInserted(contraindication.inserted)
                .contraindicationSkippedInvalid(contraindication.skippedInvalid)
                .paddedCodes(contraindication.padded)
                .build();
        log.info("병용금기 가져오기 완료 mappingPairs={} contraindicationInserted={} skippedInvalid={} padded={}",
                result.getMappingPairs(), result.getContraindicationInserted(),
                result.getContraindicationSkippedInvalid(), result.getPaddedCodes());
        return result;
    }

    private MappingCounts importMapping(Path file) {
        MappingCounts counts = new MappingCounts();
        Map<String, Boolean> cancelledByPair = new LinkedHashMap<>();
        try (DurCsvReader reader = DurCsvReader.open(file)) {
            requireColumns(reader, "품목기준코드", "제품코드(개정후)", "취소일자");
            Map<String, String> row;
            while ((row = reader.next()) != null) {
                counts.rowsRead++;
                String productCode = row.get("제품코드(개정후)").trim();
                if (productCode.isEmpty()) {
                    counts.skippedNoProductCode++;
                    continue;
                }
                String itemSeq = row.get("품목기준코드").trim();
                String normalized = normalizeProductCode(productCode);
                if (!NINE_DIGITS.matcher(itemSeq).matches() || !NINE_DIGITS.matcher(normalized).matches()) {
                    counts.skippedInvalid++;
                    continue;
                }
                boolean cancelled = !row.get("취소일자").trim().isEmpty();
                cancelledByPair.merge(itemSeq + "|" + normalized, cancelled, (previous, current) -> previous && current);
            }
        } catch (IOException e) {
            throw new BusinessException("약품 코드 연결 파일을 읽을 수 없습니다.");
        }

        jdbcTemplate.update("DELETE FROM drug_code_mapping");
        List<Object[]> batch = new ArrayList<>(BATCH_SIZE);
        for (Map.Entry<String, Boolean> entry : cancelledByPair.entrySet()) {
            String[] pair = entry.getKey().split("\\|");
            batch.add(new Object[] { pair[0], pair[1], entry.getValue() });
            if (batch.size() == BATCH_SIZE) {
                jdbcTemplate.batchUpdate(INSERT_MAPPING, batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            jdbcTemplate.batchUpdate(INSERT_MAPPING, batch);
        }
        counts.pairs = cancelledByPair.size();
        return counts;
    }

    private ContraindicationCounts importContraindications(Path file) {
        ContraindicationCounts counts = new ContraindicationCounts();
        jdbcTemplate.update("DELETE FROM dur_contraindication");
        List<Object[]> batch = new ArrayList<>(BATCH_SIZE);
        try (DurCsvReader reader = DurCsvReader.open(file)) {
            requireColumns(reader, "제품코드A", "제품코드B", "제품명A", "제품명B", "고시번호", "고시적용일", "금기사유");
            Map<String, String> row;
            while ((row = reader.next()) != null) {
                counts.rowsRead++;
                String rawA = row.get("제품코드A").trim();
                String rawB = row.get("제품코드B").trim();
                String codeA = normalizeProductCode(rawA);
                String codeB = normalizeProductCode(rawB);
                if (!NINE_DIGITS.matcher(codeA).matches() || !NINE_DIGITS.matcher(codeB).matches()) {
                    counts.skippedInvalid++;
                    continue;
                }
                if (!rawA.equals(codeA)) {
                    counts.padded++;
                }
                if (!rawB.equals(codeB)) {
                    counts.padded++;
                }
                batch.add(new Object[] {
                        codeA, codeB, rawA, rawB,
                        truncate(row.get("제품명A"), 200), truncate(row.get("제품명B"), 200),
                        truncate(row.get("고시번호"), 20), parseDate(row.get("고시적용일")),
                        truncate(row.get("금기사유"), 500) });
                if (batch.size() == BATCH_SIZE) {
                    jdbcTemplate.batchUpdate(INSERT_CONTRAINDICATION, batch);
                    counts.inserted += batch.size();
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) {
                jdbcTemplate.batchUpdate(INSERT_CONTRAINDICATION, batch);
                counts.inserted += batch.size();
            }
        } catch (IOException e) {
            throw new BusinessException("병용금기 파일을 읽을 수 없습니다.");
        }
        return counts;
    }

    static String normalizeProductCode(String code) {
        String trimmed = code == null ? "" : code.trim();
        if (trimmed.length() == 8 && trimmed.chars().allMatch(Character::isDigit)) {
            return "0" + trimmed;
        }
        return trimmed;
    }

    private static void requireColumns(DurCsvReader reader, String... columns) {
        for (String column : columns) {
            if (!reader.header().contains(column)) {
                throw new BusinessException("파일에 필요한 열이 없습니다: " + column);
            }
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }

    private static Date parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Date.valueOf(LocalDate.parse(value.trim()));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Path findLatest(Path directory, Pattern pattern, String label) {
        if (!Files.isDirectory(directory)) {
            throw new BusinessException("가져올 폴더가 없습니다.");
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files
                    .filter(path -> pattern.matcher(path.getFileName().toString()).matches())
                    .max(Comparator.comparing(path -> path.getFileName().toString()))
                    .orElseThrow(() -> new BusinessException(label + "을 찾을 수 없습니다."));
        } catch (IOException e) {
            throw new BusinessException("가져올 폴더를 읽을 수 없습니다.");
        }
    }

    private static class MappingCounts {
        int rowsRead;
        int pairs;
        int skippedNoProductCode;
        int skippedInvalid;
    }

    private static class ContraindicationCounts {
        int rowsRead;
        int inserted;
        int skippedInvalid;
        int padded;
    }
}
