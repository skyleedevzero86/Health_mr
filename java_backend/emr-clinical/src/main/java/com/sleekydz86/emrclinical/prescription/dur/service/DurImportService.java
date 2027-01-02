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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Slf4j
@Service
public class DurImportService {

    private static final int BATCH_SIZE = 1000;
    private static final Pattern MAPPING_FILE = Pattern.compile("건강보험심사평가원_약가마스터_의약품표준코드_\\d{8}\\.csv");
    private static final Pattern CONTRAINDICATION_FILE = Pattern.compile("한국의약품안전관리원_병용금기약물_\\d{8}\\.csv");
    private static final int REMOVED_SAMPLES = 10;
    private static final int PAGE_SIZE = 20_000;
    private static final String[] CONTRAINDICATION_COLUMNS =
            {"제품코드A", "제품코드B", "제품명A", "제품명B", "고시번호", "고시적용일", "금기사유"};
    private static final Pattern NINE_DIGITS = Pattern.compile("\\d{9}");

    private static final String INSERT_MAPPING =
            "INSERT INTO drug_code_mapping (item_seq, product_code, cancelled) VALUES (?, ?, ?)";
    private static final String INSERT_CONTRAINDICATION =
            "INSERT INTO dur_contraindication (product_code_a, product_code_b, product_code_a_raw, product_code_b_raw, "
                    + "product_name_a, product_name_b, notice_no, applied_date, reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private final JdbcTemplate jdbcTemplate;

    @Value("${dur.import.directory-path:samples/data/병용금기약물}")
    private String directoryPath;

    private double minimumRatio = 0.9;

    public DurImportService(@Qualifier("mysqlDataSource") DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Value("${dur.import.minimum-ratio:0.9}")
    void setMinimumRatio(double minimumRatio) {
        if (!(minimumRatio > 0 && minimumRatio <= 1)) {
            throw new IllegalArgumentException("dur.import.minimum-ratio 는 0보다 크고 1 이하여야 합니다.");
        }
        this.minimumRatio = minimumRatio;
    }

    @Transactional
    public DurImportResult importAll() {
        Path directory = Paths.get(directoryPath);
        Path mappingFile = findLatest(directory, MAPPING_FILE, "약품 코드 연결 파일");
        Path contraindicationFile = findLatest(directory, CONTRAINDICATION_FILE, "병용금기 파일");

        MappingCounts mapping = new MappingCounts();
        Map<String, Boolean> newMapping = readMapping(mappingFile, mapping);
        Map<Long, Integer> newPairs = checkContraindications(contraindicationFile);
        int checkedPairs = newPairs.size();
        mapping.removed = requireEnough("약품 코드 연결", "drug_code_mapping", "mapping_id", "item_seq", "product_code",
                newMapping.size(), (itemSeq, productCode) -> newMapping.containsKey(itemSeq + "|" + productCode));
        int removedPairs = requireEnough("병용금기", "dur_contraindication", "dur_id", "product_code_a", "product_code_b",
                newPairs.size(), (codeA, codeB) -> isValidPair(codeA, codeB) && newPairs.containsKey(pairKey(codeA, codeB)));

        replaceMapping(newMapping);
        mapping.pairs = newMapping.size();
        newPairs.clear();
        ContraindicationCounts contraindication = importContraindications(contraindicationFile, newPairs);
        if (newPairs.size() != checkedPairs) {
            throw new BusinessException("병용금기 파일이 가져오는 도중 바뀌어 자료를 바꾸지 않았습니다. 파일을 모두 옮긴 뒤 다시 가져와 주세요.");
        }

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
                .mappingRemoved(mapping.removed)
                .contraindicationDuplicates(contraindication.duplicates)
                .contraindicationRemoved(removedPairs)
                .build();
        log.info("병용금기 가져오기 완료 mappingPairs={} mappingRemoved={} contraindicationInserted={} removed={} duplicates={} skippedInvalid={} padded={}",
                result.getMappingPairs(), result.getMappingRemoved(), result.getContraindicationInserted(), result.getContraindicationRemoved(),
                result.getContraindicationDuplicates(), result.getContraindicationSkippedInvalid(), result.getPaddedCodes());
        return result;
    }

    private int requireEnough(String label, String table, String id, String first, String second, int incoming,
                              BiPredicate<String, String> kept) {
        if (incoming == 0) {
            throw new BusinessException(label + " 자료를 바꾸지 않았습니다. 새 파일에 넣을 수 있는 자료가 한 건도 없습니다.");
        }
        int current = Objects.requireNonNullElse(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM (SELECT DISTINCT " + first + ", " + second
                + " FROM " + table + ") pairs", Integer.class), 0);
        Set<String> removed = new LinkedHashSet<>();
        String page = "SELECT " + id + ", " + first + ", " + second + " FROM " + table + " WHERE " + id + " > ? ORDER BY " + id + " LIMIT " + PAGE_SIZE;
        long[] last = {0, PAGE_SIZE};
        while (last[1] == PAGE_SIZE) {
            last[1] = 0;
            jdbcTemplate.query(page, row -> {
                last[0] = row.getLong(1);
                last[1]++;
                if (!kept.test(row.getString(2), row.getString(3))) {
                    removed.add(row.getString(2) + "-" + row.getString(3));
                }
            }, last[0]);
        }
        if (!removed.isEmpty()) {
            log.warn("{} 자료에서 전에 있던 {}건 가운데 {}건이 새 파일에 없습니다. 앞의 몇 건={}", label, current, removed.size(),
                    removed.stream().limit(REMOVED_SAMPLES).toList());
        }
        double minimum = current * minimumRatio;
        if (incoming < minimum || current - removed.size() < minimum) {
            throw new BusinessException(String.format("%s 자료를 바꾸지 않았습니다. 지금 %,d건인데 새 파일은 %,d건이고 지금 자료 가운데 %,d건이 빠집니다. "
                    + "지금 자료의 %s%% 이상이 남아야 바꿉니다. 파일이 온전한지 확인해 주세요.", label, current, incoming, removed.size(),
                    BigDecimal.valueOf(minimumRatio).movePointRight(2).stripTrailingZeros().toPlainString()));
        }
        return removed.size();
    }

    private static void requireIntact(String label, DurCsvReader reader, int missing) {
        if (reader.damagedRows() > 0) {
            throw new BusinessException(String.format("%s 파일이 깨졌거나 잘려 자료를 바꾸지 않았습니다. 칸 수나 글자가 맞지 않는 줄이 %,d개입니다.",
                    label, reader.damagedRows()));
        }
        if (missing > 0) {
            throw new BusinessException(String.format("%s 파일에 꼭 있어야 할 값이 빈 줄이 %,d개라 자료를 바꾸지 않았습니다.", label, missing));
        }
    }

    private static long pairKey(String codeA, String codeB) {
        return Long.parseLong(codeA) * 1_000_000_000L + Long.parseLong(codeB);
    }

    private static boolean isValidPair(String codeA, String codeB) {
        return NINE_DIGITS.matcher(codeA).matches() && NINE_DIGITS.matcher(codeB).matches();
    }

    private static boolean isRepeated(Map<Long, Integer> pairs, String codeA, String codeB, Map<String, String> row) {
        int rest = Objects.hash(row.get("고시번호"), row.get("고시적용일"), row.get("금기사유"));
        Integer previous = pairs.putIfAbsent(pairKey(codeA, codeB), rest);
        return previous != null && previous == rest;
    }

    private Map<Long, Integer> checkContraindications(Path file) {
        Map<Long, Integer> pairs = new HashMap<>();
        int missing = 0;
        try (DurCsvReader reader = DurCsvReader.open(file)) {
            requireColumns(reader, CONTRAINDICATION_COLUMNS);
            Map<String, String> row;
            while ((row = reader.next()) != null) {
                if (row.get("제품코드A").isBlank() || row.get("제품코드B").isBlank() || row.get("금기사유").isBlank()) {
                    missing++;
                    continue;
                }
                String codeA = normalizeProductCode(row.get("제품코드A"));
                String codeB = normalizeProductCode(row.get("제품코드B"));
                if (isValidPair(codeA, codeB)) {
                    isRepeated(pairs, codeA, codeB, row);
                }
            }
            requireIntact("병용금기", reader, missing);
        } catch (IOException e) {
            throw new BusinessException("병용금기 파일을 읽을 수 없습니다.");
        }
        return pairs;
    }

    private Map<String, Boolean> readMapping(Path file, MappingCounts counts) {
        int missing = 0;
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
                if (itemSeq.isEmpty()) {
                    missing++;
                    continue;
                }
                String normalized = normalizeProductCode(productCode);
                if (!NINE_DIGITS.matcher(itemSeq).matches() || !NINE_DIGITS.matcher(normalized).matches()) {
                    counts.skippedInvalid++;
                    continue;
                }
                boolean cancelled = !row.get("취소일자").trim().isEmpty();
                cancelledByPair.merge(itemSeq + "|" + normalized, cancelled, (previous, current) -> previous && current);
            }
            requireIntact("약품 코드 연결", reader, missing);
        } catch (IOException e) {
            throw new BusinessException("약품 코드 연결 파일을 읽을 수 없습니다.");
        }
        return cancelledByPair;
    }

    private void replaceMapping(Map<String, Boolean> cancelledByPair) {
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
    }

    private ContraindicationCounts importContraindications(Path file, Map<Long, Integer> pairs) {
        ContraindicationCounts counts = new ContraindicationCounts();
        jdbcTemplate.update("DELETE FROM dur_contraindication");
        List<Object[]> batch = new ArrayList<>(BATCH_SIZE);
        try (DurCsvReader reader = DurCsvReader.open(file)) {
            requireColumns(reader, CONTRAINDICATION_COLUMNS);
            Map<String, String> row;
            while ((row = reader.next()) != null) {
                counts.rowsRead++;
                String rawA = row.get("제품코드A").trim();
                String rawB = row.get("제품코드B").trim();
                String codeA = normalizeProductCode(rawA);
                String codeB = normalizeProductCode(rawB);
                if (!isValidPair(codeA, codeB)) {
                    counts.skippedInvalid++;
                    continue;
                }
                if (isRepeated(pairs, codeA, codeB, row)) {
                    counts.duplicates++;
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
            requireIntact("병용금기", reader, 0);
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
        int removed;
    }

    private static class ContraindicationCounts {
        int rowsRead;
        int inserted;
        int skippedInvalid;
        int padded;
        int duplicates;
    }
}
