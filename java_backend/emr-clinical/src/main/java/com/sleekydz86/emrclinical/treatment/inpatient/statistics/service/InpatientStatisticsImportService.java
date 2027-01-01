package com.sleekydz86.emrclinical.treatment.inpatient.statistics.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.entity.InpatientStatisticsEntity;
import com.sleekydz86.emrclinical.treatment.inpatient.statistics.repository.InpatientStatisticsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class InpatientStatisticsImportService {

    private static final int REPLACE_ATTEMPTS = 5;
    private static final String ALL_TYPES = "전체";
    private static final List<String> YEAR_TITLES = List.of("연도", "진료년도");
    private static final List<String> REGION_TITLES = List.of("시도", "지역");
    private static final List<String> REGION_CODE_TITLES = List.of("지역코드");
    private static final List<String> TYPE_TITLES = List.of("진료형태별", "종별");
    private static final List<String> VISIT_TITLES = List.of("내원", "입내원일수");
    private static final List<String> BENEFIT_TITLES = List.of("진료", "급여일수");
    private static final List<String> FEE_TITLES = List.of("총진료비", "진료비");
    private static final List<String> BENEFIT_FEE_TITLES = List.of("공단부담", "급여비");

    private final InpatientStatisticsRepository statisticsRepository;
    private final RegionCodeExtractor regionCodeExtractor;
    private final StatisticsCacheVersion cacheVersion;
    private final PlatformTransactionManager transactionManager;

    public void importFromXls(String xlsFilePath) {
        try {
            List<InpatientStatisticsEntity> statistics = parseXlsFile(xlsFilePath);
            if (statistics.isEmpty()) {
                throw new BusinessException("파일에 넣을 통계가 없어 기존 자료를 그대로 둡니다.");
            }

            replaceWithRetry(statistics);

            log.info("입원일수 통계 데이터 임포트 완료: {}건", statistics.size());
        } catch (Exception e) {
            log.error("XLS 파일 임포트 실패", e);
            throw new RuntimeException("XLS 파일 임포트 실패: " + e.getMessage());
        }
    }

    private void replaceWithRetry(List<InpatientStatisticsEntity> statistics) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        for (int attempt = 1; ; attempt++) {
            try {
                transaction.executeWithoutResult(status -> {
                    replaceSameRows(statistics.stream().map(InpatientStatisticsEntity::copyForInsert).toList());
                    cacheVersion.renewAfterCommit(InpatientStatisticsService.CACHE_PREFIX);
                });
                return;
            } catch (PessimisticLockingFailureException e) {
                if (attempt == REPLACE_ATTEMPTS) {
                    throw e;
                }
                log.warn("다른 가져오기와 겹쳐 입원일수 통계를 처음부터 다시 바꿉니다. {}번째 시도", attempt);
            }
        }
    }

    private void replaceSameRows(List<InpatientStatisticsEntity> statistics) {
        Map<RowKey, InpatientStatisticsEntity> incoming = new LinkedHashMap<>();
        statistics.forEach(entity -> incoming.put(RowKey.of(entity), entity));
        Set<String> years = statistics.stream().map(InpatientStatisticsEntity::getStatisticsYear).collect(Collectors.toSet());

        List<Long> replaced = statisticsRepository.lockByStatisticsYearIn(years).stream()
                .filter(saved -> incoming.containsKey(RowKey.of(saved)))
                .map(InpatientStatisticsEntity::getStatisticsId)
                .toList();
        if (!replaced.isEmpty()) {
            statisticsRepository.deleteAllByIdInBatch(replaced);
        }
        statisticsRepository.saveAll(incoming.values());
    }

    private List<InpatientStatisticsEntity> parseXlsFile(String xlsFilePath) {
        List<InpatientStatisticsEntity> statistics = new ArrayList<>();

        try (InputStream is = createInputStream(xlsFilePath);
             Workbook workbook = WorkbookFactory.create(is)) {

            Sheet sheet = workbook.getSheetAt(0);
            Layout layout = findLayout(sheet);

            for (int i = layout.firstDataRow(); i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) continue;

                InpatientStatisticsEntity entity = parseRow(row, layout);
                if (entity != null) {
                    statistics.add(entity);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("XLS 파일 읽기 실패", e);
        }

        return statistics;
    }

    private InputStream createInputStream(String xlsFilePath) throws IOException {
        if (xlsFilePath.startsWith("classpath:") || !Paths.get(xlsFilePath).isAbsolute()) {
            String resourcePath = xlsFilePath.startsWith("classpath:")
                    ? xlsFilePath.substring("classpath:".length())
                    : xlsFilePath;
            Resource resource = new ClassPathResource(resourcePath);
            return resource.getInputStream();
        } else {
            Path filePath = Paths.get(xlsFilePath);
            return Files.newInputStream(filePath);
        }
    }

    private Layout findLayout(Sheet sheet) {
        long feeUnit = 1;
        for (int i = 0; i <= sheet.getLastRowNum(); i++) {
            List<String> titles = texts(sheet.getRow(i));
            if (titles.stream().anyMatch(title -> title.contains("단위") && title.contains("천원"))) {
                feeUnit = 1000;
            }
            int yearAt = position(List.of(titles), YEAR_TITLES);
            int regionAt = position(List.of(titles), REGION_TITLES);
            if (yearAt < 0 || regionAt < 0) {
                continue;
            }
            List<String> next = texts(sheet.getRow(i + 1));
            boolean twoLines = next.size() > yearAt && !next.get(yearAt).matches("\\d{4}");
            List<List<String>> lines = twoLines ? List.of(next, titles) : List.of(titles);
            Layout layout = new Layout(i + lines.size(), feeUnit, yearAt, regionAt,
                    position(lines, REGION_CODE_TITLES), position(lines, TYPE_TITLES),
                    position(lines, VISIT_TITLES), position(lines, BENEFIT_TITLES),
                    position(lines, FEE_TITLES), position(lines, BENEFIT_FEE_TITLES));
            if (layout.visitAt() >= 0 && layout.benefitAt() >= 0 && layout.feeAt() >= 0 && layout.benefitFeeAt() >= 0) {
                return layout;
            }
        }
        throw new BusinessException("제목 줄에서 연도와 시도와 일수와 진료비 칸을 찾지 못해 기존 자료를 그대로 둡니다.");
    }

    private List<String> texts(Row row) {
        List<String> texts = new ArrayList<>();
        for (int i = 0; row != null && i < row.getLastCellNum(); i++) {
            String text = getCellValueAsString(row.getCell(i));
            texts.add(text == null ? "" : text);
        }
        return texts;
    }

    private static int position(List<List<String>> lines, List<String> names) {
        for (String name : names) {
            for (List<String> line : lines) {
                if (line.contains(name)) {
                    return line.indexOf(name);
                }
            }
        }
        return -1;
    }

    private InpatientStatisticsEntity parseRow(Row row, Layout layout) {
        String year = getCellValueAsString(row.getCell(layout.yearAt()));
        String regionName = getCellValueAsString(row.getCell(layout.regionAt()));
        String type = layout.typeAt() < 0 ? ALL_TYPES : getCellValueAsString(row.getCell(layout.typeAt()));
        if (year == null || !year.matches("\\d{4}") || regionName == null || regionName.isBlank() || type == null || type.isBlank()) {
            return null;
        }

        return InpatientStatisticsEntity.builder()
                .statisticsYear(year)
                .institutionType(type)
                .regionCode(layout.regionCodeAt() < 0
                        ? regionCodeExtractor.extractRegionCode(regionName)
                        : getCellValueAsString(row.getCell(layout.regionCodeAt())))
                .regionName(regionName)
                .visitDays(parseLong(getCellValueAsString(row.getCell(layout.visitAt()))))
                .benefitDays(parseLong(getCellValueAsString(row.getCell(layout.benefitAt()))))
                .medicalFee(parseLong(getCellValueAsString(row.getCell(layout.feeAt()))) * layout.feeUnit())
                .benefitFee(parseLong(getCellValueAsString(row.getCell(layout.benefitFeeAt()))) * layout.feeUnit())
                .dataSource("국민건강보험공단")
                .dataDate(LocalDate.now())
                .build();
    }

    private String getCellValueAsString(Cell cell) {
        if (cell == null) return null;

        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue().trim();
            case NUMERIC:
                if (DateUtil.isCellDateFormatted(cell)) {
                    return cell.getDateCellValue().toString();
                } else {
                    double numericValue = cell.getNumericCellValue();
                    if (numericValue == (long) numericValue) {
                        return String.valueOf((long) numericValue);
                    } else {
                        return String.valueOf(numericValue);
                    }
                }
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                return cell.getCellFormula();
            default:
                return null;
        }
    }

    private Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(value.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private record Layout(int firstDataRow, long feeUnit, int yearAt, int regionAt, int regionCodeAt, int typeAt,
                          int visitAt, int benefitAt, int feeAt, int benefitFeeAt) {
    }

    private record RowKey(String year, String region, String type) {

        private static RowKey of(InpatientStatisticsEntity entity) {
            return new RowKey(entity.getStatisticsYear(),
                    regionOf(entity), entity.getInstitutionType());
        }
    }

    static String regionOf(InpatientStatisticsEntity entity) {
        return String.valueOf(entity.getRegionCode() == null || entity.getRegionCode().isBlank()
                ? entity.getRegionName() : entity.getRegionCode());
    }
}
